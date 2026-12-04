package ru.pearl.walk;

import android.content.res.AssetManager;

import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.Vad;
import com.k2fsa.sherpa.onnx.VadModelConfig;

/** GigaAM v3 and its speech detector run from the APK on the recognition worker. */
final class GigaAmSpeech implements AutoCloseable {
    private static final String ASSETS = "speech_recognition/";
    static final int SAMPLE_RATE = 16_000;
    private final AssetManager assets;
    private final OfflineRecognizer recognizer;

    GigaAmSpeech(AssetManager assets) {
        this.assets = assets;
        OfflineRecognizerConfig config = new OfflineRecognizerConfig();
        config.getFeatConfig().setSampleRate(SAMPLE_RATE);
        config.getFeatConfig().setFeatureDim(64);
        config.getModelConfig().setNumThreads(Math.min(2, Runtime.getRuntime().availableProcessors()));
        config.getModelConfig().setTokens(ASSETS + "tokens.txt");
        config.getModelConfig().getNemo().setModel(ASSETS + "model.int8.onnx");
        recognizer = new OfflineRecognizer(assets, config);
    }

    Vad newSegmenter() {
        VadModelConfig config = new VadModelConfig();
        config.setSampleRate(SAMPLE_RATE);
        config.getSileroVadModelConfig().setModel(ASSETS + "silero_vad.onnx");
        config.getSileroVadModelConfig().setMinSpeechDuration(.18f);
        config.getSileroVadModelConfig().setMinSilenceDuration(.55f);
        config.getSileroVadModelConfig().setMaxSpeechDuration(12f);
        return new Vad(assets, config);
    }

    String transcribe(float[] speech) {
        OfflineStream stream = recognizer.createStream();
        try {
            stream.acceptWaveform(speech, SAMPLE_RATE);
            recognizer.decode(stream);
            return recognizer.getResult(stream).getText().trim();
        } finally {
            stream.release();
        }
    }

    @Override public void close() { recognizer.release(); }
}
