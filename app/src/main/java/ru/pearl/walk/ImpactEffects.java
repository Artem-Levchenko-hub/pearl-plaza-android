package ru.pearl.walk;

import java.util.Arrays;
import java.util.IdentityHashMap;

/** Scene-local deformation and a small pool of independent collision fragments. */
final class ImpactEffects {
    enum Surface { CAR, FIXTURE, FACADE }

    static final int DRAW_DENTS = 3;
    private static final int DENT_CAPACITY = 40;
    private static final int PIECE_CAPACITY = 36;
    private static final float DENT_DISTANCE = 62f;
    private static final float PIECE_SECONDS = 5f;
    private static final float MIN_DENT_SPEED = 3.8f;

    final float[] dents = new float[DRAW_DENTS * 4];
    final float[] surface = new float[DRAW_DENTS * 4];
    final Piece[] pieces = new Piece[PIECE_CAPACITY];
    private final Dent[] marks = new Dent[DENT_CAPACITY];
    private final IdentityHashMap<RideSystem.Vehicle, BodyDent> carDents = new IdentityHashMap<>();
    private final float[] nearest = new float[DRAW_DENTS];
    private final World.Contact groundContact = new World.Contact();
    private int nextMark, nextPiece, markCount, livePieces, serial;
    private float shake, shakeAge;

    ImpactEffects() {
        for (int i = 0; i < pieces.length; i++) pieces[i] = new Piece();
        for (int i = 0; i < marks.length; i++) marks[i] = new Dent();
    }

    static final class Piece {
        float x, y, z, radius, angle, life;
        float vx, vy, vz, spin, touchDelay;
        boolean metal, resting;
    }

    private static final class Dent {
        float x, y, z, nx, nz, radius, strength, kind;
    }

    static final class BodyDent {
        float x, y, z, nx, nz, strength;
    }

    Surface contact(World.Solid solid, boolean vehicle, float x, float y, float z,
                    float nx, float nz, float closingSpeed, boolean viewedVehicle) {
        if (!(closingSpeed >= 1f) || !Float.isFinite(closingSpeed) || !Float.isFinite(x + y + z)) return null;
        float length = (float) Math.hypot(nx, nz);
        if (!(length > .01f) || !Float.isFinite(length)) return null;
        nx /= length;
        nz /= length;
        float force = unit((closingSpeed - 1.15f) / 17f);
        if (viewedVehicle && force > shake) {
            shake = force;
            shakeAge = 0f;
        }
        boolean fixture = solid == null || Float.isFinite(solid.height)
                || Math.max(solid.maxX - solid.minX, solid.maxZ - solid.minZ) < 3.25f;
        if (!vehicle && closingSpeed > MIN_DENT_SPEED) {
            record(x, y, z, nx, nz, force, fixture ? 2f : 1f);
        }
        if (force > .14f) scatter(x, y, z, nx, nz, force, fixture || vehicle);
        if (vehicle) return Surface.CAR;
        return fixture ? Surface.FIXTURE : Surface.FACADE;
    }

    void crumple(RideSystem.Vehicle ride, float x, float y, float z,
                 float nx, float nz, float closingSpeed) {
        if (ride.kind != RideSystem.Kind.CAR || !(closingSpeed > MIN_DENT_SPEED)
                || !Float.isFinite(closingSpeed + x + y + z + nx + nz)) return;
        BodyDent d = carDents.get(ride);
        if (d == null) {
            d = new BodyDent();
            carDents.put(ride, d);
        }
        float dx = x - ride.x, dz = z - ride.z;
        float c = (float) Math.cos(ride.heading), s = (float) Math.sin(ride.heading);
        float localX = c * dx + s * dz, localZ = c * dz - s * dx;
        float strength = .28f + .72f * unit((closingSpeed - MIN_DENT_SPEED) / 17f);
        if (Math.hypot(localX - d.x, localZ - d.z) < .64f) strength = unit(d.strength + strength * .55f);
        d.x = localX;
        d.y = Math.max(.2f, Math.min(ride.model.height - .12f, y - ride.y));
        d.z = localZ;
        d.nx = c * nx + s * nz;
        d.nz = c * nz - s * nx;
        d.strength = strength;
    }

    BodyDent bodyDent(RideSystem.Vehicle ride) { return carDents.get(ride); }

    private void record(float x, float y, float z, float nx, float nz, float force, float kind) {
        for (int i = 0; i < markCount; i++) {
            Dent d = marks[i];
            float dx = d.x - x, dz = d.z - z;
            if (d.kind != kind || dx * dx + dz * dz > .44f || Math.abs(d.y - y) > .34f
                    || d.nx * nx + d.nz * nz < .93f || Math.abs(dx * nx + dz * nz) > .15f) continue;
            d.strength = unit(d.strength + force * .46f);
            d.radius = Math.max(d.radius, radius(force, kind));
            return;
        }
        Dent d = marks[nextMark];
        d.x = x;
        d.y = y;
        d.z = z;
        d.nx = nx;
        d.nz = nz;
        d.kind = kind;
        d.radius = radius(force, kind);
        d.strength = .28f + force * .66f;
        nextMark = (nextMark + 1) % marks.length;
        markCount = Math.min(marks.length, markCount + 1);
    }

    private static float radius(float force, float kind) {
        return kind == 1f ? .72f + .82f * force : .44f + .47f * force;
    }

    int visibleDents(float eyeX, float eyeY, float eyeZ) {
        Arrays.fill(nearest, DENT_DISTANCE * DENT_DISTANCE);
        Arrays.fill(dents, 0f);
        Arrays.fill(surface, 0f);
        int count = 0;
        for (int i = 0; i < markCount; i++) {
            Dent d = marks[i];
            float dx = d.x - eyeX, dy = d.y - eyeY, dz = d.z - eyeZ;
            float distance = dx * dx + dy * dy + dz * dz;
            int slot = DRAW_DENTS - 1;
            if (distance >= nearest[slot]) continue;
            while (slot > 0 && distance < nearest[slot - 1]) {
                nearest[slot] = nearest[slot - 1];
                System.arraycopy(dents, (slot - 1) * 4, dents, slot * 4, 4);
                System.arraycopy(surface, (slot - 1) * 4, surface, slot * 4, 4);
                slot--;
            }
            nearest[slot] = distance;
            int at = slot * 4;
            dents[at] = d.x;
            dents[at + 1] = d.y;
            dents[at + 2] = d.z;
            dents[at + 3] = d.strength;
            surface[at] = d.nx;
            surface[at + 1] = d.nz;
            surface[at + 2] = d.radius;
            surface[at + 3] = d.kind;
            count = Math.min(DRAW_DENTS, count + 1);
        }
        return count;
    }

    private void scatter(float x, float y, float z, float nx, float nz, float force, boolean metal) {
        int number = 3 + (int) (force * 6f);
        int seed = serial++ * 37;
        for (int i = 0; i < number; i++) {
            Piece p = pieces[nextPiece];
            nextPiece = (nextPiece + 1) % pieces.length;
            if (p.life <= 0f) livePieces++;
            float spread = variation(seed + i * 13) - .5f;
            float away = .6f + force * (1.15f + 2.5f * variation(seed + i * 7 + 3));
            p.radius = .035f + variation(seed + i * 29 + 11) * (.035f + .06f * force);
            p.x = x + nx * (p.radius + .08f) + nz * spread * .28f;
            p.y = y + i * .012f;
            p.z = z + nz * (p.radius + .08f) - nx * spread * .28f;
            p.vx = nx * away + nz * spread * (1f + 5f * force);
            p.vz = nz * away - nx * spread * (1f + 5f * force);
            p.vy = .8f + force * (1.2f + 2.6f * variation(seed + i * 23 + 1));
            p.spin = spread * (13f + 15f * force);
            p.angle = spread * 5f;
            p.life = PIECE_SECONDS;
            p.touchDelay = .16f;
            p.metal = metal;
            p.resting = false;
        }
    }

    private static float variation(int index) {
        int bits = (index + 1) * 0x9e3779b9;
        bits ^= bits >>> 16;
        return (bits & 0xffff) / 65535f;
    }

    boolean hasPieces() { return livePieces > 0; }
    float cameraPitch() { return shake * .038f * (float) Math.sin(shakeAge * 23f); }
    void resetCamera() { shake = 0f; }

    void advance(World world, float dt) {
        if (shake > .001f) {
            shakeAge += dt;
            shake *= (float) Math.exp(-6.5f * dt);
        }
        if (!hasPieces()) return;
        for (Piece p : pieces) {
            if (p.life <= 0f) continue;
            p.life = Math.max(0f, p.life - dt);
            if (p.life == 0f) {
                livePieces--;
                continue;
            }
            p.touchDelay = Math.max(0f, p.touchDelay - dt);
            if (p.resting) continue;
            int steps = Math.max(1, (int) Math.ceil(dt * 120f));
            for (int i = 0; i < steps && !p.resting; i++) advancePiece(world, p, dt / steps);
        }
    }

    private void advancePiece(World world, Piece p, float dt) {
        float nx = p.x + p.vx * dt, nz = p.z + p.vz * dt;
        p.vy -= 9.5f * dt;
        float ny = p.y + p.vy * dt;
        float radius = p.radius;
        if (world.contactHeight(nx, nz, radius, ny - radius + .015f, ny - radius, ny + radius, groundContact)) {
            float approach = p.vx * groundContact.nx + p.vz * groundContact.nz;
            if (approach < 0f) {
                p.vx -= 1.26f * approach * groundContact.nx;
                p.vz -= 1.26f * approach * groundContact.nz;
            }
            nx = p.x;
            nz = p.z;
            p.spin *= .62f;
        }
        float floor = world.floorBelow(nx, nz, p.y + radius + .02f);
        if (Float.isFinite(floor) && ny < floor + radius) {
            ny = floor + radius;
            p.vy = p.vy < -.66f ? p.vy * -.27f : 0f;
            p.vx *= .70f;
            p.vz *= .70f;
            p.spin *= .63f;
            p.resting = p.vy == 0f && p.vx * p.vx + p.vz * p.vz < .045f;
        }
        p.x = nx;
        p.y = ny;
        p.z = nz;
        p.angle += p.spin * dt;
    }

    void disturbPieces(RideSystem.Vehicle ride, float fromX, float fromY, float fromZ, float dt) {
        if (!hasPieces() || !(dt > 0f)) return;
        float vx = (ride.x - fromX) / dt, vz = (ride.z - fromZ) / dt;
        float speed = (float) Math.hypot(vx, vz);
        if (speed < 1.25f) return;
        float scale = Math.min(.56f, 5.5f / speed);
        for (Piece p : pieces) {
            if (p.life <= 0f || p.touchDelay > 0f || p.y < Math.min(ride.y, fromY) - .12f
                    || p.y > Math.max(ride.y, fromY) + .95f || ride.gap2(p.x, p.z) > p.radius * p.radius) continue;
            p.resting = false;
            p.vx = vx * scale;
            p.vz = vz * scale;
            p.vy = .65f + Math.min(2.2f, speed * .14f);
            p.spin += 3.6f;
            p.touchDelay = .24f;
        }
    }

    private static float unit(float value) { return Math.max(0f, Math.min(1f, value)); }
}
