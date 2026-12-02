package ru.pearl.walk;

/** The passenger stays planted on the forward bench while the hull moves and bobs. */
final class BoatPassenger {
    static final float BENCH_TOP = .35f;
    private final float[] pose = new float[32], expression = new float[5];
    private final float[] palette = {.63f, .83f, .77f, .36f, .40f, .52f, .95f, .74f, .64f, .29f, .23f, .19f};

    void draw(Scene scene, NpcRenderer renderer, WaterSystem water, float eyeX, float eyeY, float eyeZ,
              float[] lighting) {
        WaterSystem.Board boat = water.boat();
        if (boat == null) return;
        float dx = boat.x - eyeX, dz = boat.z - eyeZ;
        if (dx * dx + dz * dz > 125f * 125f) return;
        float c = (float) Math.cos(boat.heading), s = (float) Math.sin(boat.heading);
        pose[0] = boat.x - s * WaterSystem.BOAT_PASSENGER_Z;
        pose[1] = boat.y + BENCH_TOP - .21f;
        pose[2] = boat.z + c * WaterSystem.BOAT_PASSENGER_Z;
        for (int i = 0; i < scene.planes.length; i += 4) {
            float px = scene.planes[i], py = scene.planes[i + 1], pz = scene.planes[i + 2];
            float center = px * pose[0] + py * (boat.y + .63f) + pz * pose[2] + scene.planes[i + 3];
            if (center < -.78f * (Math.abs(px) + Math.abs(py) + Math.abs(pz))) return;
        }

        float time = water.passengerTime();
        float breath = (float) Math.sin(time * 2.1f);
        float gesture = 0f;
        BoatDialogue.Line line = water.boatLine();
        if (line == BoatDialogue.Line.REPLY) {
            float age = water.boatLineSeconds();
            gesture = smooth(Math.min(age * 3.8f, ((float) line.duration - age) * 3.2f));
        }
        // The feet rest on the floorboards and she looks back towards the rower.
        pose[3] = -c;
        pose[4] = -s;
        pose[5] = .565f;
        rotation(6, -.06f + .013f * breath - .07f * gesture);
        rotation(8, 1.48f);
        rotation(10, .95f);
        rotation(12, 1.52f);
        rotation(14, .91f);
        rotation(16, .36f);
        rotation(18, .70f);
        rotation(20, .37f + .26f * gesture);
        rotation(22, .64f + .80f * gesture);
        pose[26] = 1f;
        pose[28] = .93f;
        pose[29] = .91f;
        rotation(30, .13f + .11f * (float) Math.sin(time * .78f) - .13f * gesture);
        expression[0] = .04f + .16f * gesture;
        expression[1] = -.026f + .092f * gesture;
        expression[3] = 1f;
        renderer.drawStory(scene, eyeX, eyeY, eyeZ, lighting, false,
                BirthdayStageData.VLAD_GUEST_MODEL, palette, pose, expression);
    }

    private void rotation(int index, float angle) {
        pose[index] = (float) Math.cos(angle);
        pose[index + 1] = (float) Math.sin(angle);
    }

    private static float smooth(float value) {
        float x = Math.max(0f, Math.min(1f, value));
        return x * x * (3f - 2f * x);
    }
}
