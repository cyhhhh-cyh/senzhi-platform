package cn.senzhi;

import static cn.senzhi.Accounts.*;

import cn.senzhi.store.NatureMapper;
import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class PhotoService {
  public record Photo(
      BufferedImage pixels, byte[] jpeg, String sample, byte[] original, String mime) {}

  private final NatureMapper catalog;

  public PhotoService(NatureMapper catalog) {
    this.catalog = catalog;
  }

  public Photo read(MultipartFile file, String sample) {
    boolean supplied = file != null && !file.isEmpty();
    if (supplied && sample != null && !sample.isBlank()) throw bad("请上传一张图片或选择一张样图");
    if (!supplied && (sample == null || sample.isBlank())) throw bad("请先选择一张照片");
    try {
      if (!supplied) {
        var row = catalog.species(sample);
        if (row == null || row.get("photo") == null) throw bad("这条物种档案没有演示照片");
        try (var in = new ClassPathResource("static" + row.get("photo")).getInputStream()) {
          return decode(in, sample);
        }
      }
      if (file.getSize() > 10 * 1024 * 1024L) throw bad("图片超过 10 MB");
      try (var in = file.getInputStream()) {
        return decode(in, null);
      }
    } catch (IOException e) {
      throw bad("图片无法读取，请选择有效的 JPG 或 PNG 文件");
    }
  }

  // Retain the original file. Rotate its display copy according to the camera orientation.
  private BufferedImage orient(BufferedImage img, byte[] bytes) {
    int orientation = 1;
    try {
      var meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
      var dir = meta.getFirstDirectoryOfType(ExifIFD0Directory.class);
      if (dir != null && dir.getInteger(ExifIFD0Directory.TAG_ORIENTATION) != null)
        orientation = dir.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
    } catch (IOException | ImageProcessingException ignored) {
      return img;
    }
    int w = img.getWidth(), h = img.getHeight();
    AffineTransform transform =
        switch (orientation) {
          case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
          case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
          case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
          case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
          case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
          case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
          case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
          default -> null;
        };
    if (transform == null) return img;
    boolean swap = orientation >= 5;
    var corrected = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_ARGB);
    var g = corrected.createGraphics();
    g.drawImage(img, transform, null);
    g.dispose();
    return corrected;
  }

  private Photo decode(InputStream in, String sample) throws IOException {
    byte[] original = in.readAllBytes();
    try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(original))) {
      var readers = ImageIO.getImageReaders(stream);
      if (!readers.hasNext()) throw bad("请选择 JPG 或 PNG 图片");
      ImageReader reader = readers.next();
      try {
        String fmt = reader.getFormatName();
        if (!fmt.equalsIgnoreCase("JPEG") && !fmt.equalsIgnoreCase("PNG"))
          throw bad("支持 JPG 和 PNG 图片");
        reader.setInput(stream, true, true);
        int w = reader.getWidth(0), h = reader.getHeight(0);
        if (w < 1 || h < 1 || (long) w * h > 40_000_000L) throw bad("请将照片缩小到 4000 万像素以内");
        var param = reader.getDefaultReadParam();
        int shrink = Math.max(1, Math.max(w, h) / 2200);
        param.setSourceSubsampling(shrink, shrink, 0, 0);
        BufferedImage raw = orient(reader.read(0, param), original);
        double scale = Math.min(1, 1600.0 / Math.max(raw.getWidth(), raw.getHeight()));
        int wide = Math.max(1, (int) Math.round(scale * raw.getWidth())),
            high = Math.max(1, (int) Math.round(scale * raw.getHeight()));
        BufferedImage img = new BufferedImage(wide, high, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, wide, high);
        g.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(raw, 0, 0, wide, high, null);
        g.dispose();
        var out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpeg", out);
        return new Photo(
            img,
            out.toByteArray(),
            sample,
            original,
            fmt.equalsIgnoreCase("PNG") ? "image/png" : "image/jpeg");
      } finally {
        reader.dispose();
      }
    }
  }
}
