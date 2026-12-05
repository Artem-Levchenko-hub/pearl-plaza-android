package ru.pearl.walk;

import android.util.Log;
import java.io.IOException;

/** Uses the authored opening frame for the fisherman seated in ordinary gameplay. */
final class CanalFishermanRenderer {
    private static final float DRAW_RANGE = 42f;
    private BirthdayStageData data;
    private boolean unavailable;

    BirthdayStageData load(Scene scene) throws IOException {
        if (data == null)
            data = BirthdayStageData.read(scene.context.getAssets().open("story/" + CanalFisherman.ID + ".bin"));
        return data;
    }

    void drawIdle(Scene scene, NpcRenderer renderer, float eyeX, float eyeY, float eyeZ, float[] light) {
        float dx = eyeX - CanalFisherman.X, dz = eyeZ - CanalFisherman.Z;
        if (unavailable || dx * dx + dz * dz > DRAW_RANGE * DRAW_RANGE) return;
        try {
            BirthdayStageData stage = load(scene);
            BirthdayStageData.Frame idle = stage.sample(0f);
            BirthdayStageProps props = scene.authoredProps();
            props.draw(scene.vp, light, eyeX, eyeY, eyeZ, stage, idle, false);
            BirthdayStageData.Npc fisher = idle.npcs[0];
            renderer.drawStory(scene, eyeX, eyeY, eyeZ, light, false,
                    fisher.model, fisher.palette, fisher.pose, fisher.extra);
            props.draw(scene.vp, light, eyeX, eyeY, eyeZ, stage, idle, true);
        } catch (IOException failure) {
            unavailable = true;
            Log.e("PearlWalk", "Cannot load the seated canal fisherman", failure);
        }
    }
}
