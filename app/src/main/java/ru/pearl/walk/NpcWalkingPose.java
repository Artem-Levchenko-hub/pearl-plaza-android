package ru.pearl.walk;

/** Foot contacts in world coordinates, with heel strike and toe-off on the visible shoes. */
final class NpcWalkingPose {
    private static final float HALF_WIDTH = .102f, ANKLE = .112f;
    private static final float SEEK_HEIGHT = .18f;

    private static final class Foot {
        float x, y, z, heading, phase;
    }

    // Per-leg ankle targets in the model's units. Bone lengths stay the same across poses.
    final float[] forward = new float[2], height = new float[2], pitch = new float[2],
            shift = new float[2], twist = new float[2];
    private final Foot[] planted = {new Foot(), new Foot()};
    private int actorId = -1;
    private float lastTime, lastX, lastZ;

    void clear() { actorId = -1; }

    void sample(World world, NpcSystem.Actor actor, float width, float scaleY, float run, float blend) {
        float x = actor.x, z = actor.z, heading = actor.heading;
        float s = (float) Math.sin(heading), c = (float) Math.cos(heading);
        float stance = .60f - .10f * run;
        boolean courier = actor.kind == NpcSystem.Kind.RIVAL;
        float stride = courier ? 1.18f + .15f * (actor.appearance & 3) + .32f * run : 1.19f + .45f * run;
        float reach = courier ? .285f : .36f;
        float landing = Math.min(reach - .035f, stride * stance * .49f) * blend;
        float elapsed = actor.elapsed - lastTime;
        if (elapsed < 0f) elapsed += 10f;
        boolean reset = actor.id != actorId || elapsed > .23f
                || Math.hypot(x - lastX, z - lastZ) > .42f;
        actorId = actor.id;
        lastTime = actor.elapsed;
        lastX = x;
        lastZ = z;
        for (int i = 0; i < 2; i++) {
            Foot contact = planted[i];
            float side = (i == 0 ? -HALF_WIDTH : HALF_WIDTH) * width;
            float phase = actor.phase + .5f * i;
            phase -= (int) phase;
            boolean support = phase < stance;
            if (reset || phase < contact.phase) {
                float start = landing - stride * Math.min(stance, phase) * blend;
                contact.x = x + side * c + start * s;
                contact.z = z + side * s - start * c;
                contact.y = floor(world, actor.y, contact.x, contact.z);
                contact.heading = heading;
            }
            contact.phase = phase;

            float px = contact.x, py = contact.y, pz = contact.z;
            float footAngle;
            if (support) {
                float u = phase / stance;
                footAngle = .25f * (1f - smooth(u / .24f)) - .40f * smooth((u - .65f) / .35f);
            } else {
                float t = (phase - stance) / (1f - stance);
                float ahead = landing + (1f - phase) * stride * blend;
                float tx = x + side * c + ahead * s, tz = z + side * s - ahead * c;
                float ease = smooth(t);
                px += (tx - px) * ease;
                pz += (tz - pz) * ease;
                float ground = floor(world, actor.y, px, pz);
                float arc = (float) Math.sin(Math.PI * t);
                py = Math.max(ground, contact.y + (floor(world, actor.y, tx, tz) - contact.y) * ease)
                        + (.075f + .055f * run) * arc * blend;
                footAngle = -.40f + .65f * smooth(t);
            }
            footAngle *= blend;
            float heelPivot = footAngle >= 0f ? .066f : -.155f;
            float sine = (float) Math.sin(footAngle), cosine = (float) Math.cos(footAngle);
            float ankleForward = heelPivot * (cosine - 1f) - ANKLE * sine;
            forward[i] = clamp(((px - x) * s - (pz - z) * c) / width + ankleForward, -.37f,
                    .12f + actor.stepClearance * (reach - .12f));
            height[i] = ANKLE * cosine + heelPivot * sine + clamp((py - actor.y) / scaleY, -.21f, .24f);
            shift[i] = clamp(((px - x) * c + (pz - z) * s - side) / width, -.082f, .082f);
            pitch[i] = footAngle;
            float turn = contact.heading - heading;
            float follow = support ? 1f : 1f - smooth((phase - stance) / (1f - stance));
            twist[i] = clamp((float) Math.atan2(Math.sin(turn), Math.cos(turn)), -.52f, .52f) * follow;
        }
    }

    private static float floor(World world, float reference, float x, float z) {
        float level = world.floorBelow(x, z, reference + SEEK_HEIGHT, .06f);
        return Float.isFinite(level) && Math.abs(level - reference) < .31f ? level : reference;
    }

    private static float smooth(float value) {
        float t = clamp(value, 0f, 1f);
        return t*t*(3f - 2f*t);
    }

    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
}
