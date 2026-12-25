package com.coolguy4six.blockvalley;
import java.nio.*;
import java.util.Random;

/** Makes the built-in step sounds as 16-bit mono WAV files. */
public class Synth {
    public static byte[] wav(float length, float muffle, int grains, float pitch, float thump, long seed) {
        Random r = new Random(seed);
        int rate = 44100, count = (int) (rate * length);
        float[] mix = new float[count];
        for (int g = 0; g < grains * 3; g++) {
            int start = g == 0 ? 0 : (int) (Math.pow(r.nextFloat(), 1.6) * count * 0.7);
            float bright = Math.max(0.03f, Math.min(0.9f, muffle * (0.5f + 0.8f * r.nextFloat())));
            float decay = 60 + 200 * r.nextFloat();
            float loud = (0.25f + 0.75f * r.nextFloat()) * (1 - (float) start / count);
            float low = 0, rumble = 0;
            for (int i = 0; i < Math.min((int) (decay * 5), count - start); i++) {
                low += (r.nextFloat() * 2 - 1 - low) * bright;
                rumble += (low - rumble) * 0.02f;
                mix[start + i] += (low - rumble) * loud * Math.exp(-i / decay) * Math.min(i / 40f, 1);
            }
        }
        float peak = 0.001f;
        for (float m : mix) peak = Math.max(peak, Math.abs(m));
        ByteBuffer b = ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + count * 2).put("WAVEfmt ".getBytes()).putInt(16)
         .putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2)
         .putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(count * 2);
        for (int i = 0; i < count; i++) {
            double t = (double) i / rate;
            double tone = Math.sin(2 * Math.PI * pitch * t) + 0.35 * Math.sin(2 * Math.PI * pitch * 2.3 * t) * Math.exp(-40 * t);
            double v = mix[i] / peak * 0.55 + tone * Math.exp(-32 * t) * Math.min(t * 500, 1) * thump * 0.4;
            v *= Math.min((count - i) / 600.0, 1);
            b.putShort((short) (Math.max(-1, Math.min(1, v)) * 19000));
        }
        return b.array();
    }
}
