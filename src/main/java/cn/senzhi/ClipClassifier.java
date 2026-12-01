package cn.senzhi;

import ai.onnxruntime.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class ClipClassifier implements AutoCloseable {
  public static final String NAME = "CLIP ViT-B/32 · INT8";

  public record Match(String id, double similarity) {}

  public record Result(List<Match> candidates, boolean uncertain) {}

  private final OrtEnvironment env;
  private final OrtSession session;
  private final Map<String, float[]> vectors;
  private static final float[] MEAN = {.48145466f, .4578275f, .40821073f},
      STD = {.26862954f, .26130258f, .27577711f};

  public ClipClassifier(@Value("${senzhi.model}") String path, ObjectMapper json) throws Exception {
    try (var input = new ClassPathResource("clip-text-vectors.json").getInputStream()) {
      vectors = json.readValue(input, new TypeReference<>() {});
    }
    env = OrtEnvironment.getEnvironment();
    try (var options = new OrtSession.SessionOptions()) {
      options.setIntraOpNumThreads(
          Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors())));
      options.setInterOpNumThreads(1);
      session = env.createSession(Files.readAllBytes(Path.of(path)), options);
    }
  }

  public Result predict(BufferedImage source) {
    BufferedImage crop = new BufferedImage(224, 224, BufferedImage.TYPE_INT_RGB);
    int w = source.getWidth(),
        h = source.getHeight(),
        side = Math.min(w, h),
        x = (w - side) / 2,
        y = (h - side) / 2;
    Graphics2D g = crop.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.drawImage(source, 0, 0, 224, 224, x, y, x + side, y + side, null);
    g.dispose();
    int n = 224 * 224;
    int[] rgb = crop.getRGB(0, 0, 224, 224, null, 0, 224);
    float[] raw = new float[3 * n];
    for (int c = 0; c < 3; c++)
      for (int i = 0; i < n; i++)
        raw[c * n + i] = (((rgb[i] >> (16 - 8 * c)) & 255) / 255f - MEAN[c]) / STD[c];
    try (var tensor =
            OnnxTensor.createTensor(env, FloatBuffer.wrap(raw), new long[] {1, 3, 224, 224});
        var response = session.run(Map.of("pixel_values", tensor))) {
      float[] image = ((float[][]) response.get("image_embeds").orElseThrow().getValue())[0];
      double norm = 0;
      for (float i : image) norm += i * i;
      norm = Math.sqrt(norm);
      List<Match> all = new ArrayList<>();
      double other = -1;
      for (var term : vectors.entrySet()) {
        float[] text = term.getValue();
        double similarity = 0;
        for (int i = 0; i < image.length; i++) similarity += image[i] * text[i];
        similarity /= norm;
        if (term.getKey().startsWith("_")) other = Math.max(other, similarity);
        else all.add(new Match(term.getKey(), similarity));
      }
      all.sort(Comparator.comparingDouble(Match::similarity).reversed());
      double first = all.get(0).similarity();
      boolean uncertain =
          first < .235 || first - all.get(1).similarity() < .018 || first - other < .014;
      return new Result(List.copyOf(all.subList(0, 3)), uncertain);
    } catch (OrtException e) {
      throw new IllegalStateException("本地模型推理失败", e);
    }
  }

  public void close() throws OrtException {
    session.close();
  }
}
