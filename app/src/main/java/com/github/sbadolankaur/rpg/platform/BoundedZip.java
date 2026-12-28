package com.github.sbadolankaur.rpg.platform;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.zip.ZipInputStream;

/** Validates archive metadata before expanding files into memory. */
public final class BoundedZip {
  private static final int END_SIGNATURE = 0x06054b50;
  private static final int ENTRY_SIGNATURE = 0x02014b50;

  private BoundedZip() {}

  public static Map<String, byte[]> read(
      byte[] bytes, int maxBytes, int maxEntries, int maxPath, ToIntFunction<String> fileLimit) {
    if (bytes.length > maxBytes) throw new Invalid("size");
    var expected = entries(bytes, maxEntries, maxPath);
    var files = new LinkedHashMap<String, byte[]>();
    long expanded = 0;
    try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
      for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        String name = entry.getName();
        if (!expected.remove(name)) throw new Invalid("schema");
        int limit =
            entry.isDirectory()
                ? 0
                : Math.min(fileLimit.applyAsInt(name), (int) (maxBytes - expanded));
        byte[] data = zip.readNBytes(Math.addExact(limit, 1));
        if (data.length > limit) throw new Invalid("size");
        expanded += data.length;
        if (!entry.isDirectory()) files.put(name, data);
      }
    } catch (IOException | IllegalArgumentException invalid) {
      throw new Invalid("schema");
    }
    if (!expected.isEmpty() || files.isEmpty()) throw new Invalid("schema");
    return files;
  }

  private static Set<String> entries(byte[] bytes, int maxEntries, int maxPath) {
    var data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    int end = data.capacity() - 22;
    int lower = Math.max(0, end - 65535);
    while (end >= lower
        && (data.getInt(end) != END_SIGNATURE
            || end + 22 + unsignedShort(data, end + 20) != bytes.length)) end--;
    if (end < lower) throw new Invalid("schema");
    int count = unsignedShort(data, end + 10);
    int centralSize = data.getInt(end + 12);
    int centralStart = data.getInt(end + 16);
    if (count > maxEntries) throw new Invalid("size");
    if (centralStart < 0
        || centralSize < 0
        || (long) centralStart + centralSize != end
        || data.getInt(end + 4) != 0
        || unsignedShort(data, end + 8) != count) throw new Invalid("schema");

    Set<String> names = new HashSet<>();
    Set<String> folded = new HashSet<>();
    int offset = centralStart;
    for (int i = 0; i < count; i++) {
      if (offset > end - 46 || data.getInt(offset) != ENTRY_SIGNATURE) throw new Invalid("schema");
      int flags = unsignedShort(data, offset + 8);
      int method = unsignedShort(data, offset + 10);
      int fileType = data.getInt(offset + 38) >>> 16 & 0170000;
      if ((flags & 65) != 0
          || (method != 0 && method != 8)
          || (fileType != 0 && fileType != 0100000 && fileType != 0040000))
        throw new Invalid("schema");
      int length = unsignedShort(data, offset + 28);
      int following =
          offset
              + 46
              + length
              + unsignedShort(data, offset + 30)
              + unsignedShort(data, offset + 32);
      if (length > maxPath) throw new Invalid("size");
      if (following > end || unsignedShort(data, offset + 34) != 0) throw new Invalid("schema");
      String name;
      try {
        name =
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset + 46, length))
                .toString();
      } catch (java.nio.charset.CharacterCodingException invalid) {
        throw new Invalid("schema");
      }
      checkName(name);
      if ((fileType == 0040000 && !name.endsWith("/"))
          || (fileType == 0100000 && name.endsWith("/"))
          || !folded.add(
              (name.endsWith("/") ? name.substring(0, name.length() - 1) : name)
                  .toLowerCase(Locale.ROOT))) throw new Invalid("schema");
      names.add(name);
      offset = following;
    }
    if (offset != end) throw new Invalid("schema");
    return names;
  }

  private static void checkName(String name) {
    if (name.isEmpty()
        || name.startsWith("/")
        || name.contains("\\")
        || name.contains(":")
        || name.contains("//")
        || name.chars().anyMatch(Character::isISOControl)) throw new Invalid("schema");
    for (String segment : name.split("/"))
      if (".".equals(segment) || "..".equals(segment)) throw new Invalid("schema");
  }

  private static int unsignedShort(ByteBuffer data, int offset) {
    return Short.toUnsignedInt(data.getShort(offset));
  }

  public static final class Invalid extends RuntimeException {
    public Invalid(String rule) {
      super(rule);
    }
  }
}
