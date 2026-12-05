package ru.pearl.walk;

import java.nio.FloatBuffer;

/** Recent world-space positions of the cutting edge, with a break at an obstruction. */
final class BladeTrail {
    static final float LIFETIME = .258f;
    static final int FLOATS_PER_VERTEX = 5;
    private static final int CAPACITY = 34;
    static final int MAX_VERTICES = (CAPACITY - 1) * 6;
    private static final int FLOATS_PER_SAMPLE = 7;

    private final float[] samples = new float[CAPACITY * FLOATS_PER_SAMPLE];
    private final boolean[] joinsPrevious = new boolean[CAPACITY];
    private int first, size;
    private boolean joining;

    boolean empty() { return size == 0; }

    void clear() {
        first = size = 0;
        joining = false;
    }

    void breakRibbon() { joining = false; }

    void advance(float dt) {
        while (size > 0 && samples[offset(first) + 6] + dt >= LIFETIME) dropFirst();
        for (int i = 0; i < size; i++) samples[offset(slot(i)) + 6] += dt;
    }

    void append(float[] blade, boolean left, float age) {
        if (age >= LIFETIME) return;
        if (size == CAPACITY) dropFirst();
        int slot = slot(size);
        int at = offset(slot);
        float side = left ? -1f : 1f;
        putPoint(at, blade, side * TideBladeMesh.EDGE_X, TideBladeMesh.EDGE_Y, 0f);
        putPoint(at + 3, blade, side * TideBladeMesh.TIP_X, TideBladeMesh.TIP_Y, 0f);
        // The cutting edge runs through the ribbon. The hot air curls up above it.
        samples[at + 1] -= .19f;
        samples[at + 4] += .34f;
        samples[at + 6] = age;
        joinsPrevious[slot] = joining && size > 0;
        joining = true;
        size++;
    }

    private void putPoint(int at, float[] blade, float across, float along, float depth) {
        for (int axis = 0; axis < 3; axis++) {
            samples[at + axis] = blade[12 + axis] + blade[axis] * across
                    + blade[4 + axis] * along + blade[8 + axis] * depth;
        }
    }

    void writeVertices(FloatBuffer vertices) {
        for (int i = 1; i < size; i++) {
            int next = slot(i);
            if (!joinsPrevious[next]) continue;
            int a = offset(slot(i - 1)), b = offset(next);
            vertex(vertices, a, false);
            vertex(vertices, a, true);
            vertex(vertices, b, true);
            vertex(vertices, a, false);
            vertex(vertices, b, true);
            vertex(vertices, b, false);
        }
    }

    private void vertex(FloatBuffer vertices, int sample, boolean outer) {
        int at = sample + (outer ? 3 : 0);
        vertices.put(samples[at]).put(samples[at + 1]).put(samples[at + 2]);
        vertices.put(outer ? 1f : 0f).put(1f - samples[sample + 6] / LIFETIME);
    }

    private void dropFirst() {
        first = (first + 1) % CAPACITY;
        size--;
    }

    private int slot(int i) { return (first + i) % CAPACITY; }
    private static int offset(int slot) { return FLOATS_PER_SAMPLE * slot; }
}
