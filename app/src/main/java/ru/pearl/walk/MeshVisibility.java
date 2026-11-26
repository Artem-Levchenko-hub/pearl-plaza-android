package ru.pearl.walk;

import android.content.Context;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/** Contiguous visibility ranges in one immutable index buffer. GL-thread only. */
final class MeshVisibility {
    private final float[] bounds;
    private final int[] ends;
    final int[] starts, counts;

    private MeshVisibility(int size) {
        bounds = new float[size * 6];
        ends = new int[size];
        starts = new int[(size + 1) / 2];
        counts = new int[starts.length];
    }

    static void load(Context context, Mesh[] world) throws IOException {
        InputStream source;
        try {
            source = context.getAssets().open("world.visibility");
        } catch (FileNotFoundException olderAssets) {
            return;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(source))) {
            if (in.readInt() != 0x50565231 || in.readInt() != world.length)
                throw new IOException("Invalid world visibility header");
            for (Mesh mesh : world) {
                int count = in.readInt(), size = in.readInt();
                if (count != mesh.count || size < 0 || size > count / 3)
                    throw new IOException("World visibility does not match mesh");
                if (size == 0) continue;
                MeshVisibility item = new MeshVisibility(size);
                int prior = 0;
                for (int i = 0; i < size; i++) {
                    int end = in.readInt();
                    if (end <= prior || end > count || end % 3 != 0)
                        throw new IOException("Invalid visibility index range");
                    item.ends[i] = prior = end;
                    for (int axis = 0; axis < 6; axis++) item.bounds[i*6+axis] = in.readFloat();
                }
                if (prior != count) throw new IOException("Incomplete world visibility");
                mesh.visibility = item;
            }
            if (in.read() != -1) throw new IOException("Trailing world visibility data");
        }
    }

    int collect(float[] planes) {
        int runs = 0, first = 0;
        boolean previousVisible = false;
        for (int i = 0; i < ends.length; i++) {
            boolean visible = intersects(i * 6, planes);
            if (visible) {
                if (!previousVisible) starts[runs++] = first;
                counts[runs-1] = ends[i] - starts[runs-1];
            }
            previousVisible = visible;
            first = ends[i];
        }
        return runs;
    }

    private boolean intersects(int b, float[] planes) {
        for (int p = 0; p < 24; p += 4) {
            float x = planes[p], y = planes[p+1], z = planes[p+2];
            if (x * bounds[b + (x >= 0 ? 3 : 0)] + y * bounds[b + (y >= 0 ? 4 : 1)]
                    + z * bounds[b + (z >= 0 ? 5 : 2)] + planes[p+3] < 0) return false;
        }
        return true;
    }
}
