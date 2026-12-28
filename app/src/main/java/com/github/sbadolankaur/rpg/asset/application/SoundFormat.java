package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;

record SoundFormat(String type, long durationMillis) {
  static final int MAX_BYTES = 25 * 1024 * 1024;
  private static final int[] RATES = {44100, 48000, 32000};
  private static final int[] MPEG1 = {
    0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320
  };
  private static final int[] MPEG2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};

  static SoundFormat inspect(byte[] bytes) {
    if (bytes.length > MAX_BYTES || bytes.length < 4) throw invalid();
    if (prefix(bytes, 0, "OggS")) return ogg(bytes);
    int start = 0;
    if (prefix(bytes, 0, "ID3")) {
      if (bytes.length < 10 || u(bytes, 3) < 2 || u(bytes, 3) > 4) throw invalid();
      start = 10;
      int tag = 0;
      for (int i = 6; i < 10; i++) {
        if (u(bytes, i) > 127) throw invalid();
        tag = tag * 128 + u(bytes, i);
      }
      start += tag + ((u(bytes, 5) & 16) == 0 ? 0 : 10);
    }
    long micros = 0;
    for (int pos = start; pos + 4 <= bytes.length; ) {
      if (bytes.length - pos == 128 && prefix(bytes, pos, "TAG")) break;
      int header = u(bytes, pos + 1);
      int version = header >> 3 & 3;
      int rateIndex = u(bytes, pos + 2) >> 2 & 3;
      int bitrate = u(bytes, pos + 2) >> 4;
      if (u(bytes, pos) != 255
          || (header & 224) != 224
          || (header & 6) != 2
          || version == 1
          || rateIndex == 3
          || bitrate == 0
          || bitrate == 15) throw invalid();
      int rate = RATES[rateIndex] / (version == 3 ? 1 : version == 2 ? 2 : 4);
      int samples = version == 3 ? 1152 : 576;
      int length =
          samples / 8 * 1000 * (version == 3 ? MPEG1 : MPEG2)[bitrate] / rate
              + (u(bytes, pos + 2) >> 1 & 1);
      if (length > bytes.length - pos) throw invalid();
      micros += samples * 1_000_000L / rate;
      pos += length;
    }
    if (micros == 0) throw invalid();
    return new SoundFormat("audio/mpeg", micros / 1000);
  }

  private static SoundFormat ogg(byte[] bytes) {
    int rate = 0;
    int serial = 0;
    int offset = 0;
    long last = -1;
    while (offset + 27 <= bytes.length) {
      if (!prefix(bytes, offset, "OggS") || u(bytes, offset + 4) != 0) throw invalid();
      int segments = u(bytes, offset + 26);
      int data = offset + 27 + segments;
      if (data > bytes.length) throw invalid();
      int length = 0;
      for (int i = offset + 27; i < data; i++) length += u(bytes, i);
      if (length > bytes.length - data) throw invalid();
      if (offset == 0) {
        serial = (int) little(bytes, offset + 14, 4);
        if (length >= 19 && prefix(bytes, data, "OpusHead")) {
          rate = 48000;
        } else if (length >= 30 && u(bytes, data) == 1 && prefix(bytes, data + 1, "vorbis")) {
          rate = (int) little(bytes, data + 12, 4);
        }
        if (rate < 1 || rate > 384000) throw invalid();
      }
      if (serial == (int) little(bytes, offset + 14, 4)) {
        long time = little(bytes, offset + 6, 8);
        if (time >= 0) last = time;
      }
      offset = data + length;
    }
    if (offset != bytes.length || last < 0 || last > Long.MAX_VALUE / 1000) throw invalid();
    return new SoundFormat("audio/ogg", last * 1000 / rate);
  }

  private static long little(byte[] bytes, int start, int length) {
    long value = 0;
    for (int i = 0; i < length; i++) value |= (long) u(bytes, start + i) << (8 * i);
    return value;
  }

  private static int u(byte[] bytes, int index) {
    return Byte.toUnsignedInt(bytes[index]);
  }

  private static boolean prefix(byte[] bytes, int offset, String text) {
    if (offset > bytes.length - text.length()) return false;
    for (int i = 0; i < text.length(); i++) {
      if (u(bytes, offset + i) != text.charAt(i)) return false;
    }
    return true;
  }

  private static CampaignException invalid() {
    return new CampaignException(Code.ASSET_INVALID);
  }
}
