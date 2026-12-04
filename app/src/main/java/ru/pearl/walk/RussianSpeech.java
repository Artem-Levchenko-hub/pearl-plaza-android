package ru.pearl.walk;

import android.content.res.AssetManager;

import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.Vad;
import com.k2fsa.sherpa.onnx.VadModelConfig;

/** Local streaming recognition with the bundled Russian Zipformer model. */
final class RussianSpeech implements AutoCloseable {
    private static final String ASSETS = "speech_recognition/";
    static final int SAMPLE_RATE = 16_000;
    private static final float[] END_PADDING = new float[SAMPLE_RATE * 3 / 10];
    private final AssetManager assets;
    private final OnlineRecognizer recognizer;

    RussianSpeech(AssetManager assets) {
        this.assets = assets;
        OnlineRecognizerConfig config = new OnlineRecognizerConfig();
        config.getFeatConfig().setSampleRate(SAMPLE_RATE);
        config.getFeatConfig().setFeatureDim(80);
        config.getModelConfig().setNumThreads(Math.min(2, Runtime.getRuntime().availableProcessors()));
        config.getModelConfig().setTokens(ASSETS + "tokens.txt");
        config.getModelConfig().setModelType("zipformer2");
        config.getModelConfig().setModelingUnit("bpe");
        config.getModelConfig().setBpeVocab(ASSETS + "bpe.vocab");
        config.getModelConfig().getTransducer().setEncoder(ASSETS + "encoder.int8.onnx");
        config.getModelConfig().getTransducer().setDecoder(ASSETS + "decoder.onnx");
        config.getModelConfig().getTransducer().setJoiner(ASSETS + "joiner.int8.onnx");
        config.setDecodingMethod("modified_beam_search");
        config.setHotwordsFile(ASSETS + "hotwords.txt");
        config.setHotwordsScore(2.5f);
        config.setEnableEndpoint(false);
        recognizer = new OnlineRecognizer(assets, config);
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
        OnlineStream stream = start();
        try {
            stream.acceptWaveform(speech, SAMPLE_RATE);
            return finish(stream);
        } finally {
            stream.release();
        }
    }

    OnlineStream start() { return recognizer.createStream(""); }

    void accept(OnlineStream stream, float[] speech) {
        stream.acceptWaveform(speech, SAMPLE_RATE);
        decodeAvailable(stream);
    }

    String finish(OnlineStream stream) {
        stream.acceptWaveform(END_PADDING, SAMPLE_RATE);
        stream.inputFinished();
        decodeAvailable(stream);
        return recognizer.getResult(stream).getText().trim();
    }

    private void decodeAvailable(OnlineStream stream) {
        while (recognizer.isReady(stream)) recognizer.decode(stream);
    }

    @Override public void close() { recognizer.release(); }
}
