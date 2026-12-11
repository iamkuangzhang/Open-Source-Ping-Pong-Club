package org.opensourcepingpong.community;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Guards the magic-byte image sniffing used before an upload is persisted. */
class MarketImageControllerTest {

  @Test
  void detectsJpegByItsMagicBytes() {
    byte[] jpeg = new byte[16];
    jpeg[0] = (byte) 0xFF;
    jpeg[1] = (byte) 0xD8;
    jpeg[2] = (byte) 0xFF;

    assertEquals("image/jpeg", MarketImageController.imageType(jpeg));
  }

  @Test
  void detectsPngByItsEightByteSignature() {
    byte[] png = {(byte) 137, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3, 4};

    assertEquals("image/png", MarketImageController.imageType(png));
  }

  @Test
  void detectsWebpWithRiffAndWebpMarkers() {
    byte[] webp = new byte[16];
    byte[] riff = "RIFF".getBytes(StandardCharsets.US_ASCII);
    byte[] fourCc = "WEBP".getBytes(StandardCharsets.US_ASCII);
    System.arraycopy(riff, 0, webp, 0, 4);
    System.arraycopy(fourCc, 0, webp, 8, 4);

    assertEquals("image/webp", MarketImageController.imageType(webp));
  }

  @Test
  void rejectsShortInputAndMismatchedDeclarations() {
    assertNull(MarketImageController.imageType(new byte[11]));

    byte[] declaredWebp = new byte[16];
    byte[] fake = "RIFF".getBytes(StandardCharsets.US_ASCII);
    System.arraycopy(fake, 0, declaredWebp, 0, 4);
    assertNull(MarketImageController.imageType(declaredWebp));
  }

  @Test
  void rejectsPayloadThatOnlyPretendsToBeAnImageInItsExtension() {
    byte[] text = "not-an-image-at-all".getBytes(StandardCharsets.US_ASCII);

    assertNull(MarketImageController.imageType(text));
  }
}
