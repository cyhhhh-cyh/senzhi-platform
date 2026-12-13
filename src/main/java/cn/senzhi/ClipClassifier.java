package cn.senzhi;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * 本地图像识别服务（识图模块核心）。
 * 刘子健负责（四类识图任务）。
 *
 * 原理：CLIP 是“图文对齐”模型，把图片和文字描述映射到同一个向量空间。
 * 1. 把照片缩放到 224x224 并归一化，输入 ONNX 模型得到 512 维图像向量；
 * 2. 与 30 种物种的文字描述向量（clip-text-vectors.json）算余弦相似度；
 * 3. 取相似度最高的前三名作为候选；
 * 4. 分数太低、前两名太接近、或与“库外对象”向量太接近时，标记“不确定”，
 *    提示用户请专家复核——不把固定答案伪装成真实推理。
 */
@Service
public class ClipClassifier implements AutoCloseable {

  /** 模型名称，界面和数据库里都要展示。 */
  public static final String NAME = "CLIP ViT-B/32 · INT8";

  /** 一个候选：物种ID + 余弦相似度。 */
  public static class Match {
    private final String id;
    private final double similarity;

    public Match(String id, double similarity) {
      this.id = id;
      this.similarity = similarity;
    }

    public String getId() {
      return id;
    }

    public double getSimilarity() {
      return similarity;
    }
  }

  /** 识别结果：前三名候选 + 是否不确定。 */
  public static class Result {
    private final List<Match> candidates;
    private final boolean uncertain;

    public Result(List<Match> candidates, boolean uncertain) {
      this.candidates = candidates;
      this.uncertain = uncertain;
    }

    public List<Match> getCandidates() {
      return candidates;
    }

    public boolean isUncertain() {
      return uncertain;
    }
  }

  // CLIP 官方预处理的均值与标准差（归一化用）
  private static final float[] MEAN = {0.48145466f, 0.4578275f, 0.40821073f};
  private static final float[] STD = {0.26862954f, 0.26130258f, 0.27577711f};

  private final OrtEnvironment env; // ONNX Runtime 环境
  private final OrtSession session; // 加载好的模型会话
  private final Map<String, float[]> vectors; // 物种ID -> 文字向量（"库外对象"用 "_other" 键）

  public ClipClassifier(@Value("${senzhi.model}") String path, ObjectMapper json) throws Exception {
    // 1. 加载 30 种物种的文字向量（启动时读一次）
    try (java.io.InputStream input =
        new ClassPathResource("clip-text-vectors.json").getInputStream()) {
      vectors = json.readValue(input, new TypeReference<Map<String, float[]>>() {});
    }
    // 2. 加载 ONNX 模型（CPU 推理，限制线程数避免占满机器）
    env = OrtEnvironment.getEnvironment();
    try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
      options.setIntraOpNumThreads(
          Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors())));
      options.setInterOpNumThreads(1);
      session = env.createSession(Files.readAllBytes(Path.of(path)), options);
    }
  }

  /** 对一张照片做识别，返回前三名候选。 */
  public Result predict(BufferedImage source) {
    return predict(source, null);
  }

  /** 指定图鉴编号范围，在排序前筛选动物或植物。 */
  public Result predict(BufferedImage source, Set<String> speciesIds) {
    // 1. 中心裁剪成正方形，缩放到 224x224
    BufferedImage crop = new BufferedImage(224, 224, BufferedImage.TYPE_INT_RGB);
    int w = source.getWidth();
    int h = source.getHeight();
    int side = Math.min(w, h);
    int x = (w - side) / 2;
    int y = (h - side) / 2;
    Graphics2D g = crop.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.drawImage(source, 0, 0, 224, 224, x, y, x + side, y + side, null);
    g.dispose();

    // 2. 转成 RGB 浮点数组并归一化： (像素/255 - 均值) / 标准差，通道顺序 RGB
    int n = 224 * 224;
    int[] rgb = crop.getRGB(0, 0, 224, 224, null, 0, 224);
    float[] raw = new float[3 * n];
    for (int c = 0; c < 3; c++) {
      for (int i = 0; i < n; i++) {
        int channel = (rgb[i] >> (16 - 8 * c)) & 255; // 第 c 个通道的值
        raw[c * n + i] = (channel / 255f - MEAN[c]) / STD[c];
      }
    }

    // 3. 构造张量 (1,3,224,224) 推理，得到 512 维图像向量
    try (OnnxTensor tensor =
            OnnxTensor.createTensor(env, FloatBuffer.wrap(raw), new long[] {1, 3, 224, 224});
        OrtSession.Result response = session.run(Map.of("pixel_values", tensor))) {
      float[] image = ((float[][]) response.get("image_embeds").orElseThrow().getValue())[0];

      // 4. 算向量模长，用于余弦相似度归一化
      double norm = 0;
      for (float v : image) {
        norm += v * v;
      }
      norm = Math.sqrt(norm);

      // 5. 与每个物种的文字向量算余弦相似度
      List<Match> all = new ArrayList<>();
      double other = -1; // “库外对象”向量的最高相似度
      for (Map.Entry<String, float[]> term : vectors.entrySet()) {
        float[] text = term.getValue();
        double similarity = 0;
        for (int i = 0; i < image.length; i++) {
          similarity += image[i] * text[i];
        }
        similarity /= norm;
        if (term.getKey().startsWith("_")
            || (speciesIds != null && !speciesIds.contains(term.getKey()))) {
          other = Math.max(other, similarity);
        } else {
          all.add(new Match(term.getKey(), similarity));
        }
      }
      all.sort(Comparator.comparingDouble(Match::getSimilarity).reversed());
      if (all.isEmpty()) {
        return new Result(List.of(), true);
      }

      // 6. 不确定判定（三个经验阈值，说明见类注释）
      double first = all.get(0).getSimilarity();
      boolean uncertain =
          first < 0.235
              || (all.size() > 1 && first - all.get(1).getSimilarity() < 0.018)
              || first - other < 0.014;
      return new Result(List.copyOf(all.subList(0, Math.min(3, all.size()))), uncertain);
    } catch (OrtException e) {
      throw new IllegalStateException("本地模型推理失败", e);
    }
  }

  @Override
  public void close() throws OrtException {
    session.close();
  }
}
