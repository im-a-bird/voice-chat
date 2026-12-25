package voicechat;

// Author: _abird_
// Mic in, speakers out. 48 kHz, 20 ms packets, Opus (about 64 kbit/s, the codec YouTube and Discord use).
// Packet: [0x02][opus data]. Older mu-law packets (16 kHz, no marker byte) still play.
// Opus is Concentus (pure Java, BSD licence), compiled into voicechat.Audio_opus so it hot-loads with this class.

import voicechat.Audio_opus.*;

import javax.sound.sampled.*;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class Audio {
    public static final int RATE = 48000, FRAME = 960;              // 960 samples = 20 ms
    public static final byte OPUS = 2;
    public static final int BITRATE = 64000;
    private static final AudioFormat STEREO = new AudioFormat(RATE, 16, 2, true, false);

    /** One voice being played: its packets waiting, its decoder, and where it sits (set by the game thread). */
    static final class Voice {
        final ArrayDeque<short[]> queue = new ArrayDeque<>();
        OpusDecoder decoder;
        volatile float left, right;      // gain for each ear, 0 = silent
        boolean started;
        volatile long lastHeard;
        volatile boolean viaGroup;       // they reach us through a group, not by being near
    }

    final Map<String, Voice> voices = new ConcurrentHashMap<>();
    private volatile boolean running;
    private Thread micThread, speakerThread;
    volatile String micError, speakerError;
    volatile float micLevel;             // 0..1, for voice activation and the status line
    volatile long frames;                // mic chunks received, to tell "mic gives nothing" apart from other problems
    private OpusEncoder encoder;
    private final byte[] encodeBuf = new byte[1500];

    /** Makes the Opus encoder only (no mic, no speakers): for tools that just encode sound. */
    public void encoderOnly() { makeEncoder(); }

    private void makeEncoder() {
        try {
            encoder = new OpusEncoder(RATE, 1, OpusApplication.OPUS_APPLICATION_AUDIO);
            encoder.setBitrate(BITRATE);
            encoder.setComplexity(8);
            encoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
            encoder.setUseInbandFEC(true);
            encoder.setPacketLossPercent(5);
        } catch (Exception e) { micError = "Opus encoder: " + e.getMessage(); }
    }

    /** Starts the mic and the speakers. onFrame gets each 20 ms of mic audio (48 kHz, 960 samples). */
    public void start(Consumer<short[]> onFrame) {
        if (running) return;
        running = true;
        makeEncoder();
        micThread = new Thread(() -> micLoop(onFrame), "voice-chat mic");
        speakerThread = new Thread(this::speakerLoop, "voice-chat speakers");
        micThread.setDaemon(true); speakerThread.setDaemon(true);
        micThread.start(); speakerThread.start();
    }

    public void stop() {
        running = false;
        if (micThread != null) micThread.interrupt();
        if (speakerThread != null) speakerThread.interrupt();
        voices.clear();
    }

    /** Opus-encodes 20 ms of mic audio into a packet, or null if that fails. Called on the mic thread. */
    public byte[] encode(short[] s) {
        if (encoder == null) return null;
        try {
            int n = encoder.encode(s, 0, FRAME, encodeBuf, 0, encodeBuf.length);
            byte[] p = new byte[n + 1];
            p[0] = OPUS;
            System.arraycopy(encodeBuf, 0, p, 1, n);
            return p;
        } catch (Exception e) { return null; }
    }

    /** Opens the mic at a rate it accepts: 48 kHz if it can, else another rate, converted to 48 kHz. */
    private TargetDataLine openMic(AudioFormat[] chosen) throws LineUnavailableException {
        Exception last = null;
        for (float rate : new float[]{RATE, 44100, 96000, 32000, 24000, 16000})
            for (int ch : new int[]{1, 2}) {
                AudioFormat f = new AudioFormat(rate, 16, ch, true, false);
                try {
                    TargetDataLine line = AudioSystem.getTargetDataLine(f);
                    line.open(f, (int) (rate / 50) * 2 * ch * 4);
                    chosen[0] = f;
                    return line;
                } catch (Exception e) { last = e; }
            }
        throw new LineUnavailableException("no mic format worked (" + (last == null ? "no mic" : last.getMessage()) + ")");
    }

    private void micLoop(Consumer<short[]> onFrame) {
        AudioFormat[] f = new AudioFormat[1];
        try (TargetDataLine line = openMic(f)) {
            line.start();
            micError = encoder == null ? micError : null;
            float rate = f[0].getSampleRate();
            int ch = f[0].getChannels();
            int inFrame = Math.round(rate / 50);                       // input samples per 20 ms
            System.out.println("[voice-chat] mic open at " + rate + " Hz, " + ch + " channel(s); sending Opus " + BITRATE / 1000 + " kbit/s");
            byte[] buf = new byte[inFrame * 2 * ch];
            float[] mono = new float[inFrame + 1];
            float carry = 0;                                           // last sample of the previous chunk, for smooth joins
            while (running) {
                int got = 0;
                while (got < buf.length && running) got += line.read(buf, got, buf.length - got);
                if (!running) break;
                mono[0] = carry;
                for (int i = 0; i < inFrame; i++) {
                    int sum = 0;
                    for (int c = 0; c < ch; c++) { int o = 2 * (i * ch + c); sum += (short) ((buf[o] & 0xff) | (buf[o + 1] << 8)); }
                    mono[i + 1] = (float) sum / ch;
                }
                carry = mono[inFrame];
                short[] s = new short[FRAME];
                double sq = 0;
                for (int i = 0; i < FRAME; i++) {                       // straight copy at 48 kHz, else linear interpolation
                    float x;
                    if (inFrame == FRAME) x = mono[i + 1];
                    else {
                        double pos = (double) (i + 1) * inFrame / FRAME;
                        int a = (int) Math.floor(pos); double t = pos - a;
                        x = (float) (mono[Math.min(a, inFrame)] * (1 - t) + mono[Math.min(a + 1, inFrame)] * t);
                    }
                    s[i] = (short) Math.max(-32768, Math.min(32767, x));
                    sq += (double) s[i] * s[i];
                }
                micLevel = (float) Math.min(1, Math.sqrt(sq / FRAME) / 8000);
                frames++;
                onFrame.accept(s);
            }
        } catch (Exception e) {
            micError = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            System.out.println("[voice-chat] mic problem: " + micError);
        }
    }

    /** Called from the network thread for each packet that arrives. */
    public void play(String from, byte[] data, int offset) {
        int len = data.length - offset;
        if (len <= 0) return;
        Voice v = voices.computeIfAbsent(from, k -> new Voice());
        short[] s = new short[FRAME];
        if (data[offset] == OPUS) {
            try {
                if (v.decoder == null) v.decoder = new OpusDecoder(RATE, 1);
                int n = v.decoder.decode(data, offset + 1, len - 1, s, 0, FRAME, false);
                if (n <= 0) return;
            } catch (Exception e) { return; }
        } else {                                                       // old mu-law packet: 16 kHz, so each sample three times
            int n = Math.min(320, len);
            for (int i = 0; i < n; i++) { short x = ulawDecode(data[offset + i]); s[3 * i] = s[3 * i + 1] = s[3 * i + 2] = x; }
        }
        synchronized (v) {
            v.queue.add(s);
            while (v.queue.size() > 12) v.queue.poll();      // more than 240 ms behind: catch up
        }
        v.lastHeard = System.currentTimeMillis();
    }

    private void speakerLoop() {
        try (SourceDataLine line = AudioSystem.getSourceDataLine(STEREO)) {
            line.open(STEREO, FRAME * 4 * 4);                  // about 80 ms of buffer
            line.start();
            speakerError = null;
            byte[] out = new byte[FRAME * 4];
            int[] mixL = new int[FRAME], mixR = new int[FRAME];
            while (running) {
                java.util.Arrays.fill(mixL, 0); java.util.Arrays.fill(mixR, 0);
                for (Voice v : voices.values()) {
                    short[] s;
                    synchronized (v) {
                        if (!v.started && v.queue.size() < 3) continue;   // 60 ms cushion before starting
                        v.started = true;
                        s = v.queue.poll();
                        if (s == null) { v.started = false; continue; }
                    }
                    float l = v.left, r = v.right;
                    if (l <= 0 && r <= 0) continue;
                    for (int i = 0; i < FRAME; i++) { mixL[i] += (int) (s[i] * l); mixR[i] += (int) (s[i] * r); }
                }
                for (int i = 0; i < FRAME; i++) {
                    int a = Math.max(-32768, Math.min(32767, mixL[i])), b = Math.max(-32768, Math.min(32767, mixR[i]));
                    out[4 * i] = (byte) a; out[4 * i + 1] = (byte) (a >> 8);
                    out[4 * i + 2] = (byte) b; out[4 * i + 3] = (byte) (b >> 8);
                }
                line.write(out, 0, out.length);                    // blocks, which keeps us in time
            }
        } catch (Exception e) {
            speakerError = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        }
    }

    static short ulawDecode(byte b) {
        int u = ~b & 0xff, sign = u & 0x80, exp = (u >> 4) & 7, mant = u & 0x0f;
        int x = ((mant << 3) + 0x84) << exp;
        x -= 0x84;
        return (short) (sign != 0 ? -x : x);
    }
}
