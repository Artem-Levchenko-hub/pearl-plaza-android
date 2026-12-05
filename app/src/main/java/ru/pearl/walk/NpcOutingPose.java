package ru.pearl.walk;

/** Retarget the residents' shared activity clips to Denis's rig. */
final class NpcOutingPose {
    private final NpcDailyClips clips;
    private final float[] frame = new float[NpcDailyClips.CHANNELS];
    boolean cupVisible;
    float cupX, cupY, cupZ, cupHeading, cupTilt;

    NpcOutingPose(NpcDailyClips clips) { this.clips = clips; }

    void apply(NpcOutings outing, Runner hero, float[] rig, float[] hands) {
        cupVisible = false;
        float dance = outing.danceTime();
        if (dance >= 0f) {
            dancePose(rig, dance);
            return;
        }
        NpcDailyClip clip = outing.clip();
        if (clip == NpcDailyClip.NONE) return;
        float time = outing.clipTime();
        clips.sample(clip, time, frame);
        rig[9] = -frame[NpcDailyClips.HIP_DROP];
        rig[10] = -frame[NpcDailyClips.ROOT_FORWARD];
        rig[12] = frame[NpcDailyClips.TORSO_PITCH];
        rig[29] = frame[NpcDailyClips.HEAD_PITCH];
        rig[19] = frame[NpcDailyClips.HEAD_YAW];
        rig[1] = FootPlacement.sole(0f) + frame[NpcDailyClips.LEFT_LIFT];
        rig[5] = FootPlacement.sole(0f) + frame[NpcDailyClips.RIGHT_LIFT];
        rig[2] = -frame[NpcDailyClips.LEFT_STEP];
        rig[6] = -frame[NpcDailyClips.RIGHT_STEP];
        rig[16] = frame[NpcDailyClips.LEFT_UPPER];
        rig[17] = frame[NpcDailyClips.LEFT_FOREARM] - rig[16];
        rig[20] = frame[NpcDailyClips.RIGHT_UPPER];
        rig[21] = frame[NpcDailyClips.RIGHT_FOREARM] - rig[20];
        if (clip == NpcDailyClip.COFFEE_PICKUP || clip == NpcDailyClip.COFFEE_SIP)
            holdCup(hero, hands, clip, time);
    }

    private void holdCup(Runner hero, float[] hands, NpcDailyClip clip, float time) {
        float tilt = frame[NpcDailyClips.PROP_TILT];
        float sip = Math.min(1f, tilt / .72f);
        float reach = clip == NpcDailyClip.COFFEE_PICKUP
                ? Math.max(0f, 1f - Math.abs(time - .57f) / .53f) : 0f;
        float x = -.24f + .17f * sip, y = 1.15f + .39f * sip - .07f * reach;
        float z = -.30f + .16f * sip - .18f * reach;
        hands[4] = x;
        hands[5] = y;
        hands[6] = z;
        hands[7] = clip == NpcDailyClip.COFFEE_PICKUP ? Math.min(1f, time * 4f) : 1f;
        float c = (float) Math.cos(hero.heading), s = (float) Math.sin(hero.heading);
        cupVisible = frame[NpcDailyClips.PROP_GRIP] > .5f;
        cupX = hero.x + c * x - s * z;
        cupY = hero.y + y;
        cupZ = hero.z + s * x + c * z;
        cupHeading = hero.heading;
        cupTilt = tilt;
    }

    private static void dancePose(float[] rig, float time) {
        float weight = Math.min(1f, Math.min(time, 7.4f - time) * 2f);
        float beat = (float) Math.sin(time * Math.PI * 3.2f);
        float rock = beat * weight;
        rig[8] = .095f * rock;
        rig[9] = -.052f * rock * beat;
        rig[13] = .21f * rock;
        rig[14] = -.14f * rock;
        rig[16] = .58f * weight + .58f * rock;
        rig[20] = .58f * weight - .58f * rock;
        rig[17] = rig[21] = .54f * weight;
        rig[18] = .30f * weight;
        rig[22] = -.30f * weight;
        rig[1] += Math.max(0f, rock) * .075f;
        rig[5] += Math.max(0f, -rock) * .075f;
    }
}
