package com.github.sbadolankaur.rpg.asset.application;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;

/**
 * Checks an uploaded image before anything decodes it and returns the bytes to store (SEC-013). The
 * type comes from the leading bytes, the dimensions from the header, and animated images and every
 * other type are refused. PNG and JPEG are decoded and written again, which drops their metadata.
 * WebP has no decoder in the JDK, so its container is rebuilt from the image chunks alone, which
 * drops EXIF and XMP.
 */
public final class ImageInspector {
  public static final int MONSTER_BYTES = 5 * 1024 * 1024;
  public static final int MONSTER_SIDE = 4096;

  public record Image(byte[] bytes, String mediaType, int width, int height) {}

  public static final class Refused extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Refused(String reason) {
      super(reason, null, false, false);
    }
  }

  static {
    // The WebP reader registers itself through the service loader, which a packaged jar needs
    // asked.
    ImageIO.scanForPlugins();
  }

  private ImageInspector() {}

  public static Image inspect(byte[] upload, int maxBytes, int maxSide) {
    if (upload.length == 0 || upload.length > maxBytes) throw new Refused("size");
    if (startsWith(upload, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
      int[] size = pngSize(upload);
      check(size, maxSide);
      return reencode(upload, "png", "image/png", size);
    }
    if (startsWith(upload, 0xFF, 0xD8, 0xFF)) {
      int[] size = jpegSize(upload);
      check(size, maxSide);
      return reencode(upload, "jpg", "image/jpeg", size);
    }
    if (upload.length > 12
        && new String(upload, 0, 4, StandardCharsets.ISO_8859_1).equals("RIFF")
        && new String(upload, 8, 4, StandardCharsets.ISO_8859_1).equals("WEBP")) {
      return webp(upload, maxSide);
    }
    throw new Refused("type");
  }

  private static void check(int[] size, int maxSide) {
    if (size[0] < 1 || size[1] < 1 || size[0] > maxSide || size[1] > maxSide)
      throw new Refused("dimensions");
  }

  private static boolean startsWith(byte[] bytes, int... prefix) {
    if (bytes.length < prefix.length) return false;
    for (int i = 0; i < prefix.length; i++) if ((bytes[i] & 0xFF) != prefix[i]) return false;
    return true;
  }

  private static int u32(byte[] b, int at) {
    return (b[at] & 0xFF) << 24
        | (b[at + 1] & 0xFF) << 16
        | (b[at + 2] & 0xFF) << 8
        | (b[at + 3] & 0xFF);
  }

  private static int le32(byte[] b, int at) {
    return (b[at] & 0xFF)
        | (b[at + 1] & 0xFF) << 8
        | (b[at + 2] & 0xFF) << 16
        | (b[at + 3] & 0xFF) << 24;
  }

  private static int le24(byte[] b, int at) {
    return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16;
  }

  private static int[] pngSize(byte[] bytes) {
    if (bytes.length < 33 || !"IHDR".equals(new String(bytes, 12, 4, StandardCharsets.ISO_8859_1)))
      throw new Refused("header");
    int at = 8;
    while (at + 8 <= bytes.length) {
      int length = u32(bytes, at);
      String type = new String(bytes, at + 4, 4, StandardCharsets.ISO_8859_1);
      if (type.equals("acTL")) throw new Refused("animated");
      if (type.equals("IDAT") || length < 0) break;
      at += 12 + length;
    }
    return new int[] {u32(bytes, 16), u32(bytes, 20)};
  }

  private static int[] jpegSize(byte[] bytes) {
    int at = 2;
    while (at + 4 < bytes.length) {
      if ((bytes[at] & 0xFF) != 0xFF) throw new Refused("header");
      int marker = bytes[at + 1] & 0xFF;
      if (marker == 0xFF) {
        at++;
        continue;
      }
      int length = (bytes[at + 2] & 0xFF) << 8 | (bytes[at + 3] & 0xFF);
      boolean frame =
          marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
      if (frame) {
        if (at + 9 > bytes.length) throw new Refused("header");
        int height = (bytes[at + 5] & 0xFF) << 8 | (bytes[at + 6] & 0xFF);
        int width = (bytes[at + 7] & 0xFF) << 8 | (bytes[at + 8] & 0xFF);
        return new int[] {width, height};
      }
      if (marker == 0xDA || length < 2) break;
      at += 2 + length;
    }
    throw new Refused("header");
  }

  private static Image reencode(byte[] upload, String format, String mediaType, int[] size) {
    try {
      BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(upload));
      if (decoded == null || decoded.getWidth() != size[0] || decoded.getHeight() != size[1])
        throw new Refused("decode");
      BufferedImage output = decoded;
      if (format.equals("jpg") && decoded.getType() != BufferedImage.TYPE_INT_RGB) {
        output = new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_RGB);
        output.getGraphics().drawImage(decoded, 0, 0, null);
      }
      var out = new ByteArrayOutputStream();
      if (!ImageIO.write(output, format, out)) throw new Refused("encode");
      return new Image(out.toByteArray(), mediaType, size[0], size[1]);
    } catch (IOException | RuntimeException failure) {
      if (failure instanceof Refused refused) throw refused;
      throw new Refused("decode");
    }
  }

  private static Image webp(byte[] upload, int maxSide) {
    int riff = le32(upload, 4);
    if (riff < 4 || (long) riff + 8 > upload.length) throw new Refused("header");
    var kept = new ByteArrayOutputStream();
    int width = -1;
    int height = -1;
    boolean image = false;
    int at = 12;
    int end = riff + 8;
    byte[] extended = null;
    while (at + 8 <= end) {
      String type = new String(upload, at, 4, StandardCharsets.ISO_8859_1);
      int size = le32(upload, at + 4);
      int padded = size + (size & 1);
      if (size < 0 || (long) at + 8 + padded > end) throw new Refused("header");
      byte[] data = Arrays.copyOfRange(upload, at + 8, at + 8 + size);
      switch (type) {
        case "VP8X" -> {
          if (size < 10 || (data[0] & 0x02) != 0) throw new Refused("animated");
          width = le24(data, 4) + 1;
          height = le24(data, 7) + 1;
          data[0] = (byte) (data[0] & ~0x0C);
          extended = data;
        }
        case "ANIM", "ANMF" -> throw new Refused("animated");
        case "VP8 " -> {
          if (size < 10
              || (data[3] & 0xFF) != 0x9D
              || (data[4] & 0xFF) != 0x01
              || (data[5] & 0xFF) != 0x2A) throw new Refused("header");
          width = ((data[6] & 0xFF) | (data[7] & 0xFF) << 8) & 0x3FFF;
          height = ((data[8] & 0xFF) | (data[9] & 0xFF) << 8) & 0x3FFF;
          image = true;
        }
        case "VP8L" -> {
          if (size < 5 || (data[0] & 0xFF) != 0x2F) throw new Refused("header");
          int bits =
              (data[1] & 0xFF)
                  | (data[2] & 0xFF) << 8
                  | (data[3] & 0xFF) << 16
                  | (data[4] & 0xFF) << 24;
          width = (bits & 0x3FFF) + 1;
          height = ((bits >> 14) & 0x3FFF) + 1;
          image = true;
        }
        default -> {}
      }
      boolean keep =
          type.equals("VP8X") || type.equals("VP8 ") || type.equals("VP8L") || type.equals("ALPH");
      if (keep) writeChunk(kept, type, type.equals("VP8X") ? extended : data);
      at += 8 + padded;
    }
    if (!image || width < 1 || height < 1) throw new Refused("header");
    check(new int[] {width, height}, maxSide);
    byte[] body = kept.toByteArray();
    var rebuilt = new ByteArrayOutputStream();
    rebuilt.writeBytes("RIFF".getBytes(StandardCharsets.ISO_8859_1));
    writeLe32(rebuilt, body.length + 4);
    rebuilt.writeBytes("WEBP".getBytes(StandardCharsets.ISO_8859_1));
    rebuilt.writeBytes(body);
    return reencode(rebuilt.toByteArray(), "png", "image/png", new int[] {width, height});
  }

  private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
    out.writeBytes(type.getBytes(StandardCharsets.ISO_8859_1));
    writeLe32(out, data.length);
    out.writeBytes(data);
    if ((data.length & 1) == 1) out.write(0);
  }

  private static void writeLe32(ByteArrayOutputStream out, int value) {
    out.write(value);
    out.write(value >> 8);
    out.write(value >> 16);
    out.write(value >> 24);
  }
}
