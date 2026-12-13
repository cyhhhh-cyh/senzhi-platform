package cn.senzhi;

import static cn.senzhi.Accounts.bad;

import cn.senzhi.store.NatureMapper;
import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片处理服务。
 * 刘子健负责（识图模块）。
 *
 * 职责：校验上传文件（JPG/PNG、10MB、4000 万像素）、
 * 按 EXIF 方向旋转手机竖拍照片、缩放压缩成显示图、
 * 同时保留原始文件字节（任务书要求不得覆盖原始识别结果）。
 */
@Service
public class PhotoService {

  /** 处理结果：像素（给模型推理用）、压缩图、样图ID、原始文件、MIME。 */
  public static class Photo {
    private final BufferedImage pixels; // 缩放后的图像
    private final byte[] jpeg; // 压缩后的 JPG 字节（存库展示用）
    private final String sample; // 用了哪个样图（上传文件时为 null）
    private final byte[] original; // 上传的原始字节
    private final String mime; // 原始 MIME 类型

    public Photo(BufferedImage pixels, byte[] jpeg, String sample, byte[] original, String mime) {
      this.pixels = pixels;
      this.jpeg = jpeg;
      this.sample = sample;
      this.original = original;
      this.mime = mime;
    }

    public BufferedImage getPixels() {
      return pixels;
    }

    public byte[] getJpeg() {
      return jpeg;
    }

    public String getSample() {
      return sample;
    }

    public byte[] getOriginal() {
      return original;
    }

    public String getMime() {
      return mime;
    }
  }

  private final NatureMapper catalog; // 用来读取样图所属物种

  public PhotoService(NatureMapper catalog) {
    this.catalog = catalog;
  }

  /**
   * 读取图片：要么是用户上传的文件，要么是内置样图（只能二选一）。
   */
  public Photo read(MultipartFile file, String sample) {
    boolean supplied = file != null && !file.isEmpty();
    if (supplied && sample != null && !sample.isBlank()) {
      throw bad("请上传一张图片或选择一张样图");
    }
    if (!supplied && (sample == null || sample.isBlank())) {
      throw bad("请先选择一张照片");
    }
    try {
      if (!supplied) {
        // 用内置样图：从物种档案里取出图片路径
        java.util.Map<String, Object> row = catalog.species(sample);
        if (row == null || row.get("photo") == null) {
          throw bad("这条物种档案没有演示照片");
        }
        try (InputStream in = new ClassPathResource("static" + row.get("photo")).getInputStream()) {
          return decode(in, sample);
        }
      }
      if (file.getSize() > 10 * 1024 * 1024L) {
        throw bad("图片超过 10 MB");
      }
      try (InputStream in = file.getInputStream()) {
        return decode(in, null);
      }
    } catch (IOException e) {
      throw bad("图片无法读取，请选择有效的 JPG 或 PNG 文件");
    }
  }

  /** 种子特写是公开教学样片，没有对应的图鉴物种编号。 */
  public Photo readSeedSample() {
    try (InputStream in = new ClassPathResource("static/challenge/seed.jpg").getInputStream()) {
      return decode(in, null);
    } catch (IOException e) {
      throw bad("种子样片无法读取，请选择其他样图");
    }
  }

  /** 重新处理已保存的上传文件，用于识别任务重试和保存观察。 */
  public Photo readStored(byte[] original, String sample) {
    if (original == null || original.length == 0 || original.length > 10 * 1024 * 1024L) {
      throw bad("请提供 10 MB 以内的图片");
    }
    try (InputStream in = new ByteArrayInputStream(original)) {
      return decode(in, sample);
    } catch (IOException e) {
      throw bad("图片无法读取，请选择有效的 JPG 或 PNG 文件");
    }
  }

  /**
   * 按 EXIF Orientation 旋转图像。
   * 手机竖拍照片的像素是横着存的，靠 EXIF 标记方向，不处理的话显示出来是横的。
   */
  private BufferedImage orient(BufferedImage img, byte[] bytes) {
    int orientation = 1;
    try {
      com.drew.metadata.Metadata meta =
          ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
      ExifIFD0Directory dir = meta.getFirstDirectoryOfType(ExifIFD0Directory.class);
      if (dir != null && dir.getInteger(ExifIFD0Directory.TAG_ORIENTATION) != null) {
        orientation = dir.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
      }
    } catch (IOException | ImageProcessingException e) {
      return img; // 读不到 EXIF 就当没有旋转
    }

    int w = img.getWidth();
    int h = img.getHeight();
    AffineTransform transform = null;
    switch (orientation) {
      case 2:
        transform = new AffineTransform(-1, 0, 0, 1, w, 0);
        break;
      case 3:
        transform = new AffineTransform(-1, 0, 0, -1, w, h);
        break;
      case 4:
        transform = new AffineTransform(1, 0, 0, -1, 0, h);
        break;
      case 5:
        transform = new AffineTransform(0, 1, 1, 0, 0, 0);
        break;
      case 6:
        transform = new AffineTransform(0, 1, -1, 0, h, 0);
        break;
      case 7:
        transform = new AffineTransform(0, -1, -1, 0, h, w);
        break;
      case 8:
        transform = new AffineTransform(0, -1, 1, 0, 0, w);
        break;
      default:
        break;
    }
    if (transform == null) {
      return img;
    }
    boolean swap = orientation >= 5; // 5~8 会转置宽高
    BufferedImage corrected =
        new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = corrected.createGraphics();
    g.drawImage(img, transform, null);
    g.dispose();
    return corrected;
  }

  /**
   * 解码：校验格式和像素上限 → 读 EXIF 旋转 → 缩放到 1600 像素内 → 转成 JPG。
   */
  private Photo decode(InputStream in, String sample) throws IOException {
    byte[] original = in.readAllBytes(); // 原始字节，保留不覆盖
    try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(original))) {
      Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
      if (!readers.hasNext()) {
        throw bad("请选择 JPG 或 PNG 图片");
      }
      ImageReader reader = readers.next();
      try {
        String fmt = reader.getFormatName();
        if (!"JPEG".equalsIgnoreCase(fmt) && !"PNG".equalsIgnoreCase(fmt)) {
          throw bad("支持 JPG 和 PNG 图片");
        }
        reader.setInput(stream, true, true);
        int w = reader.getWidth(0);
        int h = reader.getHeight(0);
        if (w < 1 || h < 1 || (long) w * h > 40_000_000L) {
          throw bad("请将照片缩小到 4000 万像素以内");
        }
        // 超大图先按比例抽稀再解码，防止内存爆掉
        javax.imageio.ImageReadParam param = reader.getDefaultReadParam();
        int shrink = Math.max(1, Math.max(w, h) / 2200);
        param.setSourceSubsampling(shrink, shrink, 0, 0);
        BufferedImage raw = orient(reader.read(0, param), original);

        // 缩放到最长边 1600 像素，白底，双三次插值
        double scale = Math.min(1, 1600.0 / Math.max(raw.getWidth(), raw.getHeight()));
        int wide = Math.max(1, (int) Math.round(scale * raw.getWidth()));
        int high = Math.max(1, (int) Math.round(scale * raw.getHeight()));
        BufferedImage img = new BufferedImage(wide, high, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, wide, high);
        g.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(raw, 0, 0, wide, high, null);
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpeg", out);
        return new Photo(
            img,
            out.toByteArray(),
            sample,
            original,
            "PNG".equalsIgnoreCase(fmt) ? "image/png" : "image/jpeg");
      } finally {
        reader.dispose();
      }
    }
  }
}
