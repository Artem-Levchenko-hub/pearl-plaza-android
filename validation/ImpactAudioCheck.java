package ru.pearl.walk;

public final class ImpactAudioCheck {
    private static final class Heard implements ImpactAudio.Playback {
        ImpactEffects.Surface surface;
        float left, right, pitch;
        int count;

        @Override public void play(ImpactEffects.Surface surface, float left, float right, float pitch) {
            this.surface = surface;
            this.left = left;
            this.right = right;
            this.pitch = pitch;
            count++;
        }
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    public static void main(String[] args) {
        World.Solid wall = new World.Solid(new float[][] {{-4,5, 4,5, 4,6, -4,6, -4,5}});
        World.Solid post = new World.Solid(new float[][] {{-.1f,6, .1f,6, .1f,6.2f, -.1f,6.2f, -.1f,6}});
        post.height = .9f;
        ImpactEffects impacts = new ImpactEffects();
        Heard heard = new Heard();
        ImpactAudio audio = new ImpactAudio(heard);
        ImpactEffects.Surface car = impacts.contact(null, true, 0, 1, 5, 0, -1, 12, true);
        ImpactEffects.Surface fixture = impacts.contact(post, false, 0, 1, 6, 0, -1, 8, true);
        ImpactEffects.Surface facade = impacts.contact(wall, false, 0, 1, 5, 0, -1, 8, true);
        require(car == ImpactEffects.Surface.CAR && fixture == ImpactEffects.Surface.FIXTURE &&
                facade == ImpactEffects.Surface.FACADE, "each resolved material uses a distinct recording");

        audio.offer(fixture, 0, 1, 2f, 1.1f);
        audio.offer(car, 0, 1, 35f, 18f);
        audio.frame(.2f, 0, 1, 0, 1, 0);
        require(heard.count == 0, "parking nudges and faraway collisions stay silent");

        audio.offer(car, 5f, 1, 2f, 6f);
        audio.offer(facade, 5f, 1, 2f, 12f);
        audio.offer(fixture, 5f, 1, 2f, 5f);
        audio.frame(.016f, 0, 1, 0, 1, 0);
        require(heard.count == 1 && heard.surface == facade && heard.right > heard.left * 1.5f,
                "the strongest nearby contact is played from its side of the camera");
        float hard = heard.right, hardPitch = heard.pitch;
        audio.offer(facade, 5f, 1, 2f, 11f);
        audio.frame(.016f, 0, 1, 0, 1, 0);
        audio.frame(.25f, 0, 1, 0, 1, 0);
        require(heard.count == 1, "solver repeats are suppressed and never delayed");

        audio.offer(car, -5f, 1, 2f, 4f);
        audio.frame(.016f, 0, 1, 0, 1, 0);
        require(heard.count == 2 && heard.surface == car && heard.left > heard.right * 1.5f &&
                heard.left < hard && heard.pitch > hardPitch,
                "a subsequent lighter strike is quieter and higher pitched");
        System.out.println("Impact sound: material, level, spatial balance, and repeated-contact suppression passed.");
    }
}
