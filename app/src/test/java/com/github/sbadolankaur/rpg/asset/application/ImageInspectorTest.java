package com.github.sbadolankaur.rpg.asset.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** SEC-013 and T-135 for monster images. */
class ImageInspectorTest {
  private static final int BYTES = ImageInspector.MONSTER_BYTES;
  private static final int SIDE = ImageInspector.MONSTER_SIDE;

  private static byte[] encode(String format, int width, int height) throws Exception {
    var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    var out = new ByteArrayOutputStream();
    ImageIO.write(image, format, out);
    return out.toByteArray();
  }

  private static byte[] riff(byte[]... chunks) {
    int size = 4;
    for (var chunk : chunks) size += chunk.length;
    var buffer = ByteBuffer.allocate(8 + size).order(ByteOrder.LITTLE_ENDIAN);
    buffer.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(size);
    buffer.put("WEBP".getBytes(StandardCharsets.US_ASCII));
    for (var chunk : chunks) buffer.put(chunk);
    return buffer.array();
  }

  private static byte[] chunk(String type, byte[] data) {
    var buffer =
        ByteBuffer.allocate(8 + data.length + (data.length & 1)).order(ByteOrder.LITTLE_ENDIAN);
    buffer.put(type.getBytes(StandardCharsets.US_ASCII)).putInt(data.length).put(data);
    return buffer.array();
  }

  private static byte[] losslessHeader(int width, int height) {
    int bits = (width - 1) | (height - 1) << 14;
    return ByteBuffer.allocate(5)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put((byte) 0x2F)
        .putInt(bits)
        .array();
  }

  @Test
  void aPngAndAJpegAreDecodedAndWrittenAgain() throws Exception {
    var png = ImageInspector.inspect(encode("png", 64, 48), BYTES, SIDE);
    assertThat(png.mediaType()).isEqualTo("image/png");
    assertThat(png.width()).isEqualTo(64);
    assertThat(png.height()).isEqualTo(48);
    var jpeg = ImageInspector.inspect(encode("jpg", 32, 32), BYTES, SIDE);
    assertThat(jpeg.mediaType()).isEqualTo("image/jpeg");
    assertThat(ImageIO.read(new java.io.ByteArrayInputStream(jpeg.bytes()))).isNotNull();
  }

  private static byte[] fixture(String name) throws Exception {
    try (var in = ImageInspectorTest.class.getResourceAsStream("/images/" + name)) {
      return in.readAllBytes();
    }
  }

  @Test
  void aWebpIsDecodedAndWrittenAgainAsPng() throws Exception {
    var image = ImageInspector.inspect(fixture("lossless.webp"), BYTES, SIDE);
    assertThat(image.mediaType()).isEqualTo("image/png");
    assertThat(image.width()).isEqualTo(24);
    assertThat(image.height()).isEqualTo(16);
    var decoded = ImageIO.read(new java.io.ByteArrayInputStream(image.bytes()));
    assertThat(decoded.getRGB(3, 3) & 0xFFFFFF).isEqualTo(0xC81E1E);
  }

  @Test
  void aWebpLosesItsExifAndXmpMetadata() throws Exception {
    var source = fixture("lossy-with-metadata.webp");
    assertThat(new String(source, StandardCharsets.ISO_8859_1))
        .contains("location-secret", "creator-secret");
    var image = ImageInspector.inspect(source, BYTES, SIDE);
    assertThat(new String(image.bytes(), StandardCharsets.ISO_8859_1))
        .doesNotContain("location-secret", "creator-secret", "EXIF", "XMP");
  }

  @Test
  void aWebpThatIsNotAnImageFailsToDecode() {
    var source = riff(chunk("VP8L", losslessHeader(40, 30)));
    assertThatThrownBy(() -> ImageInspector.inspect(source, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
  }

  @Test
  void typesAreDecidedByTheLeadingBytesAndEverythingElseIsRefused() throws Exception {
    var svg = "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>";
    assertThatThrownBy(
            () -> ImageInspector.inspect(svg.getBytes(StandardCharsets.UTF_8), BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
    var gif = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);
    assertThatThrownBy(() -> ImageInspector.inspect(gif, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
    assertThatThrownBy(() -> ImageInspector.inspect(new byte[0], BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
  }

  @Test
  void anOversizedFileAndAnOversizedImageAreRefusedBeforeDecoding() throws Exception {
    assertThatThrownBy(() -> ImageInspector.inspect(new byte[BYTES + 1], BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
    var bytes = encode("png", 16, 16);
    // The IHDR width is rewritten to 5000. Nothing about the data would decode at that size.
    ByteBuffer.wrap(bytes).putInt(16, 5000);
    assertThatThrownBy(() -> ImageInspector.inspect(bytes, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
    var wide = riff(chunk("VP8L", losslessHeader(4097, 10)));
    assertThatThrownBy(() -> ImageInspector.inspect(wide, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
  }

  @Test
  void aDecompressionBombThatPassesTheHeaderCheckFailsToDecode() throws Exception {
    var bytes = encode("png", 16, 16);
    ByteBuffer.wrap(bytes).putInt(16, 4096).putInt(20, 4096);
    assertThatThrownBy(() -> ImageInspector.inspect(bytes, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
  }

  @Test
  void animatedImagesAreRefused() throws Exception {
    var apng = encode("png", 8, 8);
    var withAnimation = new ByteArrayOutputStream();
    withAnimation.write(apng, 0, 33);
    withAnimation.write(
        ByteBuffer.allocate(20)
            .putInt(8)
            .put("acTL".getBytes(StandardCharsets.US_ASCII))
            .putInt(2)
            .putInt(0)
            .putInt(0)
            .array());
    withAnimation.write(apng, 33, apng.length - 33);
    assertThatThrownBy(() -> ImageInspector.inspect(withAnimation.toByteArray(), BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
    var flags = new byte[10];
    flags[0] = 0x02;
    var animated = riff(chunk("VP8X", flags), chunk("VP8L", losslessHeader(8, 8)));
    assertThatThrownBy(() -> ImageInspector.inspect(animated, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
    assertThatThrownBy(() -> ImageInspector.inspect(fixture("animated.webp"), BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
  }

  @Test
  void aTruncatedFileIsRefused() throws Exception {
    var bytes = encode("png", 16, 16);
    var truncated = java.util.Arrays.copyOf(bytes, 40);
    assertThatThrownBy(() -> ImageInspector.inspect(truncated, BYTES, SIDE))
        .isInstanceOf(ImageInspector.Refused.class);
  }
}
