package ru.pearl.walk;

/** Conservative bounds around consecutive static batches, preserving draw order. */
final class MeshGroup {
    private static final int GROUP_SIZE = 4;

    private final Mesh[] meshes;
    private final int first, end;
    private final float minX, minY, minZ, maxX, maxY, maxZ;

    private MeshGroup(Mesh[] meshes, int first, int end) {
        this.meshes = meshes;
        this.first = first;
        this.end = end;

        Mesh initial = meshes[first];
        float left = initial.minX, bottom = initial.minY, north = initial.minZ;
        float right = initial.maxX, top = initial.maxY, south = initial.maxZ;
        for (int i = first + 1; i < end; i++) {
            Mesh mesh = meshes[i];
            left = Math.min(left, mesh.minX);
            bottom = Math.min(bottom, mesh.minY);
            north = Math.min(north, mesh.minZ);
            right = Math.max(right, mesh.maxX);
            top = Math.max(top, mesh.maxY);
            south = Math.max(south, mesh.maxZ);
        }
        minX = left;
        minY = bottom;
        minZ = north;
        maxX = right;
        maxY = top;
        maxZ = south;
    }

    static MeshGroup[] build(Mesh[] meshes) {
        MeshGroup[] groups = new MeshGroup[(meshes.length + GROUP_SIZE - 1) / GROUP_SIZE];
        for (int i = 0; i < groups.length; i++) {
            int first = i * GROUP_SIZE;
            groups[i] = new MeshGroup(meshes, first, Math.min(first + GROUP_SIZE, meshes.length));
        }
        return groups;
    }

    void drawVisible(int p, int uv, int color, float[] planes) {
        if (!Mesh.visible(planes, minX, minY, minZ, maxX, maxY, maxZ)) return;
        for (int i = first; i < end; i++) {
            Mesh mesh = meshes[i];
            if (mesh.visible(planes)) mesh.drawVisible(p, uv, color, planes);
        }
    }
}
