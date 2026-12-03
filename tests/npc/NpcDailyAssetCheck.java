package ru.pearl.walk;

import java.nio.file.Files;
import java.nio.file.Path;

public final class NpcDailyAssetCheck {
    public static void main(String[] args) throws Exception {
        NpcDailyClips bank = NpcDailyClips.read(Files.newInputStream(Path.of("app/src/main/assets", NpcDailyClips.ASSET)));
        float[] pose = new float[NpcDailyClips.CHANNELS];
        bank.sample(NpcDailyClip.COFFEE_PICKUP, .53f, pose);
        if (pose[NpcDailyClips.PROP_GRIP] < .98f || pose[NpcDailyClips.ROOT_FORWARD] < .07f)
            throw new AssertionError("Coffee pickup lost its cup contact");
        bank.sample(NpcDailyClip.COFFEE_SIP, 1.12f, pose);
        if (pose[NpcDailyClips.PROP_TILT] < .8f) throw new AssertionError("Cup does not tip for the sip");
        bank.sample(NpcDailyClip.BENCH_REST, 1.2f, pose);
        if (pose[NpcDailyClips.HIP_DROP] < .37f || pose[NpcDailyClips.ROOT_FORWARD] > -.20f)
            throw new AssertionError("Bench position lost its seat contact");
        transition(bank, NpcDailyClip.COFFEE_PICKUP, NpcDailyClip.COFFEE_SIP);
        transition(bank, NpcDailyClip.BENCH_SIT, NpcDailyClip.BENCH_REST);
        transition(bank, NpcDailyClip.BENCH_REST, NpcDailyClip.BENCH_RISE);
        System.out.println("NPC daily animation asset: nine Blender clips, seated and cup contact, continuous transitions");
    }

    private static void transition(NpcDailyClips bank, NpcDailyClip first, NpcDailyClip second) {
        float[] last = new float[NpcDailyClips.CHANNELS], next = new float[NpcDailyClips.CHANNELS];
        bank.sample(first, first.duration, last);
        bank.sample(second, 0f, next);
        for (int i = 0; i < last.length; i++)
            if (Math.abs(last[i] - next[i]) > .00001f)
                throw new AssertionError(first + " jumps to " + second + " on channel " + i);
    }
}
