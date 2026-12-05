package ru.pearl.walk;

import android.content.res.AssetManager;
import android.util.Log;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Runs the packaged Russian speech model on the voice synthesis worker. */
final class NpcNeuralVoice implements AutoCloseable {
    private static final String TAG = "NpcNeuralVoice";
    private static final int SAMPLE_RATE = 24_000;
    private static final int MAX_AUDIO_SAMPLES = SAMPLE_RATE * 40;
    private static final int MODEL_BYTES = 21_398_935;
    private static final long[] SCALAR = {1};
    private final AssetManager assets;
    private NpcNeuralText frontend;
    private OrtEnvironment environment;
    private OrtSession session;
    private boolean loadFailed;

    NpcNeuralVoice(AssetManager assets) {
        this.assets = assets;
    }

    byte[] synthesize(String line, boolean feminine, float speed, float pitchShift, float pitchRange) {
        if (loadFailed) return null;
        try {
            load();
            NpcNeuralText.Tokens encoded = frontend.encode(line);
            if (encoded.ids.length < 3) return null;
            long[] shape = {1, encoded.ids.length};
            try (OnnxTensor tokens = OnnxTensor.createTensor(environment, LongBuffer.wrap(encoded.ids), shape);
                 OnnxTensor stress = OnnxTensor.createTensor(environment, LongBuffer.wrap(encoded.stress), shape);
                 OnnxTensor voice = OnnxTensor.createTensor(environment, LongBuffer.wrap(new long[]{feminine ? 0 : 1}), SCALAR);
                 OnnxTensor rate = scalar(speed);
                 OnnxTensor shift = scalar(pitchShift);
                 OnnxTensor range = scalar(pitchRange)) {
                Map<String, OnnxTensor> inputs = new HashMap<>();
                inputs.put("tokens", tokens);
                inputs.put("stress", stress);
                inputs.put("voice", voice);
                inputs.put("speed", rate);
                inputs.put("pitch_shift", shift);
                inputs.put("pitch_range", range);
                try (OrtSession.Result result = session.run(inputs, Collections.singleton("audio"))) {
                    return waveform(((OnnxTensor) result.get(0)).getFloatBuffer());
                }
            }
        } catch (IOException | OrtException | RuntimeException | LinkageError error) {
            loadFailed = session == null;
            Log.w(TAG, "Offline Russian speech synthesis unavailable", error);
            return null;
        }
    }

    private void load() throws IOException, OrtException {
        if (session != null) return;
        frontend = new NpcNeuralText(assets);
        environment = OrtEnvironment.getEnvironment();
        try (InputStream file = assets.open("npc_neural/model.onnx", AssetManager.ACCESS_STREAMING);
             ReadableByteChannel input = Channels.newChannel(file);
             OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            ByteBuffer model = ByteBuffer.allocateDirect(MODEL_BYTES);
            while (model.hasRemaining()) {
                if (input.read(model) < 0) throw new IOException("Incomplete NPC voice model");
            }
            if (file.read() != -1) throw new IOException("Unexpected NPC voice model size");
            model.flip();
            options.setIntraOpNumThreads(Math.min(2, Runtime.getRuntime().availableProcessors()));
            options.setInterOpNumThreads(1);
            session = environment.createSession(model, options);
        }
    }

    private OnnxTensor scalar(float value) throws OrtException {
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(new float[]{value}), SCALAR);
    }

    private static byte[] waveform(FloatBuffer signal) {
        int length = signal.remaining();
        if (length < SAMPLE_RATE / 10 || length > MAX_AUDIO_SAMPLES) return null;
        int start = signal.position();
        float peak = 0f;
        for (int i = start; i < signal.limit(); i++) peak = Math.max(peak, Math.abs(signal.get(i)));
        if (!(peak > .0001f) || Float.isInfinite(peak)) return null;
        float gain = Math.min(1.25f, .90f / peak);
        short[] pcm = new short[length];
        for (int i = 0; i < length; i++) {
            float fade = Math.min(1f, Math.min(i + 1, length - i) / 96f);
            pcm[i] = (short) Math.round(signal.get(start + i) * gain * fade * Short.MAX_VALUE);
        }
        return NpcRussianVoice.wave(pcm, SAMPLE_RATE);
    }

    @Override public void close() {
        if (session == null) return;
        try {
            session.close();
        } catch (OrtException error) {
            Log.w(TAG, "Could not close offline voice session", error);
        } finally {
            session = null;
            frontend = null;
        }
    }
}
