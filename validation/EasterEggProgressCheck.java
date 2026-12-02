package ru.pearl.walk;

public final class EasterEggProgressCheck {
    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        EasterEggProgress progress = new EasterEggProgress();
        require(progress.notice(800) == null, "The counter must start hidden");
        progress.complete(EasterEggProgress.Egg.HAT_SHOP);
        require("Пасхалки 1 из 8".equals(progress.notice(1_000)), "An encounter should show the current total only after completion");
        require(progress.notice(3_999) != null && progress.notice(4_000) == null, "The notice must disappear after three seconds");
        int saved = progress.mask();
        progress.complete(EasterEggProgress.Egg.HAT_SHOP);
        require(progress.mask() == saved && progress.notice(4_500) == null, "Repeating a completed encounter must not add or show it again");
        progress.complete(EasterEggProgress.Egg.BOAT);
        require("Пасхалки 2 из 8".equals(progress.notice(5_000)), "A different encounter should add one to the total");
        EasterEggProgress restored = new EasterEggProgress();
        restored.restore(progress.mask() | 0x40000000);
        require(restored.mask() == progress.mask() && restored.notice(14_000) == null, "A new launch must restore valid encounters without a stale notice");
        restored.complete(EasterEggProgress.Egg.CLINIC);
        require("Пасхалки 3 из 8".equals(restored.notice(15_000)), "The restored total must include new encounters");
        restored.restore(63);
        require(restored.notice(18_000) == null, "Existing discoveries stay hidden on upgrade");
        restored.complete(EasterEggProgress.Egg.POLICE_WINDOW);
        require(restored.mask() == 127 && "Пасхалки 7 из 8".equals(restored.notice(18_500)),
                "The police window adds one without replacing any of the previous six discoveries");
        restored.complete(EasterEggProgress.Egg.ROOF_HAY);
        require(restored.mask() == 255 && "Пасхалки 8 из 8".equals(restored.notice(19_000)),
                "Landing the jump of faith completes the eight-egg counter");
        restored.complete(EasterEggProgress.Egg.ROOF_HAY);
        require(restored.mask() == 255 && restored.notice(22_000) == null,
                "Repeating the landing must not add or show it again");
        progress.restore(restored.mask());
        require(progress.mask() == 255 && progress.notice(23_000) == null,
                "Loading the completed leap restores its credit without reopening the notice");
        System.out.println("Optional encounters are counted once, restored from saves and shown for three seconds.");
    }
}
