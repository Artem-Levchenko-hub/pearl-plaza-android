package ru.pearl.walk;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** The game's projected skeletal tracks baked from the Blender source at 30 Hz. */
final class NpcDailyClips {
    static final String ASSET = "npc-daily-clips.bin";
    static final int HIP_DROP = 0, TORSO_PITCH = 1, LEFT_STEP = 2, RIGHT_STEP = 3,
            LEFT_LIFT = 4, RIGHT_LIFT = 5, LEFT_UPPER = 6, LEFT_FOREARM = 7,
            RIGHT_UPPER = 8, RIGHT_FOREARM = 9, HEAD_PITCH = 10, HEAD_YAW = 11,
            RIGHT_ARM_YAW = 12, PROP_GRIP = 13, PROP_TILT = 14, ROOT_FORWARD = 15, CHANNELS = 16;
    private static final int MAGIC = 0x4e444131, FPS = 30;

    private final float[][] tracks;

    private NpcDailyClips(float[][] tracks) { this.tracks = tracks; }

    static NpcDailyClips read(InputStream source) throws IOException {
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(source))) {
            NpcDailyClip[] clips = NpcDailyClip.values();
            if (input.readInt() != MAGIC || input.readUnsignedByte() != clips.length - 1)
                throw new IOException("Invalid daily animation header");
            float[][] tracks = new float[clips.length][];
            for (int i = 1; i < clips.length; i++) {
                int id = input.readUnsignedByte(), count = input.readUnsignedShort();
                float duration = input.readFloat();
                if (id < 1 || id >= clips.length || tracks[id] != null
                        || !Float.isFinite(duration) || Math.abs(duration - clips[id].duration) > .0001f
                        || count != Math.round(duration * FPS) + 1)
                    throw new IOException("Invalid daily animation track " + id);
                float[] values = new float[count * CHANNELS];
                for (int sample = 0; sample < values.length; sample++) {
                    values[sample] = input.readFloat();
                    if (!Float.isFinite(values[sample])) throw new IOException("Invalid daily animation sample");
                }
                tracks[id] = values;
            }
            if (input.read() != -1) throw new IOException("Extra daily animation data");
            return new NpcDailyClips(tracks);
        }
    }

    void sample(NpcDailyClip clip, float time, float[] out) {
        float[] track = tracks[clip.ordinal()];
        float frame = Math.max(0f, Math.min(track.length / CHANNELS - 1, time * FPS));
        int first = (int) frame * CHANNELS;
        int next = Math.min(first + CHANNELS, track.length - CHANNELS);
        float blend = frame - (int) frame;
        for (int i = 0; i < CHANNELS; i++)
            out[i] = track[first + i] + (track[next + i] - track[first + i]) * blend;
    }
}
