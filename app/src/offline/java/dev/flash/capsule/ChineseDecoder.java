package dev.flash.capsule;

import android.content.res.AssetManager;
import com.k2fsa.sherpa.onnx.*;
import java.io.*;
import java.nio.*;

/** Only accepts the app's mono 16-bit, 16 kHz WAV layout. */
public final class ChineseDecoder {
    public static String decode(AssetManager assets, String path, File wav) throws IOException {
        return decode(assets, path, new FileInputStream(wav), wav.length());
    }

    public static String decode(AssetManager assets, String path, InputStream sourceAudio, long length) throws IOException {
        try (Session session = new Session(assets, path)) {
            return session.decode(sourceAudio, length);
        }
    }

    private static OnlineRecognizer create(AssetManager assets, String path) {
        OnlineRecognizerConfig config = new OnlineRecognizerConfig();
        OnlineModelConfig model = config.getModelConfig();
        model.setNumThreads(2);
        model.setTokens(path + "/tokens.txt");
        model.setModelType("zipformer");
        String suffix = "-epoch-99-avg-1.int8.onnx";
        model.getTransducer().setEncoder(path + "/encoder" + suffix);
        model.getTransducer().setDecoder(path + "/decoder" + suffix);
        model.getTransducer().setJoiner(path + "/joiner" + suffix);
        // Compare up to four candidate paths only while decoding a saved recording.
        config.setDecodingMethod("modified_beam_search");
        config.setMaxActivePaths(4);
        config.setEnableEndpoint(false);
        return new OnlineRecognizer(assets, config);
    }

    /** Worker-confined model. Each recording always gets a fresh stream. */
    public static final class Session implements AutoCloseable {
        private final AssetManager assets;
        private final String path;
        private OnlineRecognizer rec;

        public Session(AssetManager assets, String path) {
            this.assets = assets;
            this.path = path;
        }

        @Override public void close() {
            if (rec != null) {
                rec.release();
                rec = null;
            }
        }

        public String decode(InputStream sourceAudio, long length) throws IOException {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(sourceAudio))) {
                byte[] header = new byte[44];
                in.readFully(header);
                ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
                int bytes = h.getInt(40);
                if (h.getInt(0) != 0x46464952 || h.getInt(8) != 0x45564157 ||
                    h.getInt(36) != 0x61746164 || h.getShort(20) != 1 || h.getShort(22) != 1 ||
                    h.getInt(24) != 16000 || h.getShort(34) != 16 || bytes <= 0 ||
                    bytes > 9600000 || bytes % 2 != 0 || length != bytes + 44L)
                    throw new IOException("Unsupported recording");
                if (rec == null) rec = create(assets, path);
                OnlineStream stream = rec.createStream("");
                try {
                    byte[] block = new byte[8000];
                    ByteBuffer source = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN);
                    float[] samples = new float[block.length / 2];
                    while (bytes > 0) {
                        int n = Math.min(bytes, block.length);
                        in.readFully(block, 0, n);
                        if (samples.length != n / 2) samples = new float[n / 2];
                        for (int i = 0; i < samples.length; i++) samples[i] = source.getShort(i * 2) / 32768f;
                        stream.acceptWaveform(samples, 16000);
                        while (rec.isReady(stream)) rec.decode(stream);
                        bytes -= n;
                    }
                    stream.acceptWaveform(new float[12800], 16000);
                    stream.inputFinished();
                    while (rec.isReady(stream)) rec.decode(stream);
                    return rec.getResult(stream).getText().trim();
                } finally { stream.release(); }
            }
        }
    }
}
