package org.opensourcepingpong.common.media;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class ImageTypes {
    private static final byte[] PNG = {(byte) 137,80,78,71,13,10,26,10};

    private ImageTypes() {}

    public static String detect(byte[] bytes) {
        if (bytes.length < 12) return null;
        if ((bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255) return "image/jpeg";
        if (Arrays.equals(PNG, Arrays.copyOf(bytes, PNG.length))) return "image/png";
        if ("RIFF".equals(new String(bytes,0,4,StandardCharsets.US_ASCII))
            && "WEBP".equals(new String(bytes,8,4,StandardCharsets.US_ASCII))) return "image/webp";
        return null;
    }
}
