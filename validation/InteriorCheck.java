package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** Exercises the production controller with overlapping public floors. */
public final class InteriorCheck {
    private static final float DT = 1f / 120;
    private static final float MIDDLE = 5.1f, TOP = 10.2f;

    private static JSONArray array(Object... values) {
        JSONArray out = new JSONArray();
        for (Object value : values) out.put(value);
        return out;
    }

    private static JSONArray rect(float x0, float z0, float x1, float z1) {
        return array(array(x0,z0),array(x1,z0),array(x1,z1),array(x0,z1),array(x0,z0));
    }

    private static JSONArray walls() {
        return array(
            array(array(rect(-16,0,-2,.2f)),0,13),
            array(array(rect(2,0,16,.2f)),0,13),
            array(array(rect(-16,0,-15.8f,60)),0,13),
            array(array(rect(15.8f,0,16,60)),0,13),
            array(array(rect(-16,59.8f,16,60)),0,13),
            array(array(rect(11,18,11.32f,22)),MIDDLE,7.6f),
            array(array(rect(-12,39,-8,43)),2.39f,2.65f),
            array(array(rect(-13,32,-11,34)),0,.72f));
    }

    private static World fixture(boolean interior) throws Exception {
        JSONArray shell = rect(-16,0,16,60);
        JSONArray shaft = rect(-2,48,2,54);
        JSONArray obstacles = array(array(rect(-15,-3,-14,-1)));
        JSONObject data = new JSONObject().put("play",rect(-30,-15,30,68))
            .put("spawn",array(0,-8)).put("yaw",Math.PI).put("supports",array())
            .put("obstacles",obstacles);
        if (interior) {
            data.put("interior", new JSONObject().put("region",array(shell))
                .put("decks",array(array(array(shell),0),
                    array(array(shell,rect(-7.9f,11,-4.1f,28),shaft),MIDDLE),
                    array(array(shell,rect(4.1f,11,7.9f,28),rect(-2,38,2,44),shaft),TOP),
                    array(array(rect(10,39,13,43)),2.60f)))
                .put("ramps",array(array(array(-6,12),array(-6,28),3,0,MIDDLE),
                    array(array(6,12),array(6,28),3,MIDDLE,TOP)))
                .put("walls",walls()));
        } else obstacles.put(array(shell));
        byte[] bytes = data.toString().getBytes(StandardCharsets.UTF_8);
        return new World(new Context() {
            @Override public AssetManager getAssets() {
                return new AssetManager() {
                    @Override public InputStream open(String name) {
                        require("world.json".equals(name), "unexpected asset " + name);
                        return new ByteArrayInputStream(bytes);
                    }
                };
            }
        });
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    private static void near(float actual, float expected, float eps, String label) {
        require(Math.abs(actual-expected)<=eps,label + ": expected " + expected + ", got " + actual);
    }

    private static Runner at(World world, float x, float z, float y) {
        Runner r = new Runner(world);
        r.x=x; r.z=z; r.y=y;
        return r;
    }

    private static void queries(World w, World old) {
        require(!old.walkable(0,3) && old.walkable(0,-8,1.1f), "legacy obstacle and outdoor save");
        require(w.solidAt(-14.5f,-2,.1f,1) && old.solidAt(-14.5f,-2,.1f,1), "legacy neighbour");
        require(w.walkable(0,3,0) && w.blocksVehicle(0,.15f,.17f), "pedestrian doorway");
        require(!w.interiorAt(0,-8) && !w.blocksVehicle(0,-.8f,.17f), "outside region");
        for (float y : new float[]{0,MIDDLE,TOP}) {
            near(w.floorNear(12,35,y),y,.001f,"overlapping receivers");
            require(w.walkable(12,35,y),"valid storey save");
        }
        require(!w.walkable(12,35,3),"unsupported save");
        near(w.floorNear(-6,20,2.55f),2.55f,.001f,"lower ramp midpoint");
        near(w.floorNear(6,20,7.65f),7.65f,.001f,"upper ramp midpoint");
        require(!w.solidAt(11.16f,20,.17f,1) && w.solidAt(11.16f,20,.17f,6.1f)
            && !w.solidAt(11.16f,20,.17f,11.2f),"eye collision at the middle floor only");
        require(w.solidAt(12,35,.17f,MIDDLE-.10f),"eye inside slab");
        near(w.ceilingAbove(12,35,.17f,1.85f),MIDDLE-.21f,.001f,"slab underside");
        near(w.floorNear(0,41,TOP),MIDDLE,.001f,"upper-only opening");
        near(w.floorNear(0,51,TOP),0,.001f,"shared opening");
    }

    private static void walkTo(Runner r, float x, float z) {
        for (int tick=0;tick<3600;tick++) {
            float dx=x-r.x,dz=z-r.z,d=(float)Math.hypot(dx,dz);
            if (d<.08f) return;
            float gain=Math.min(.78f,.9f*d)/d;
            r.step(dx*gain,dz*gain,DT);
        }
        throw new AssertionError("blocked toward " + x + "," + z + " at " + r.x + "," + r.z + "," + r.y);
    }

    private static void route(World w) {
        Runner r = new Runner(w);
        walkTo(r,0,5); near(r.y,0,.025f,"street to vestibule");
        walkTo(r,-6,10); walkTo(r,-6,30); near(r.y,MIDDLE,.025f,"first ascent");
        walkTo(r,9,30); walkTo(r,9,10); walkTo(r,6,10);
        walkTo(r,6,30); near(r.y,TOP,.025f,"second ascent");
        walkTo(r,6,10); near(r.y,MIDDLE,.025f,"upper ramp descent");
        walkTo(r,9,10); walkTo(r,9,30); walkTo(r,-6,30);
        walkTo(r,-6,10); near(r.y,0,.025f,"lower ramp descent");
        walkTo(r,0,5); walkTo(r,0,-8);
        require(!w.interiorAt(r.x,r.z),"return to street");
    }

    private static void feet(World w) throws Exception {
        for (float y : new float[]{MIDDLE,TOP}) {
            Runner r = at(w,12,35,y);
            try (InputStream capture = new FileInputStream("app/src/main/assets/gait.bin")) {
                GaitPose pose = new GaitPose(capture);
                for (int i=0;i<48;i++) pose.update(w,r,DT);
                for (int foot : new int[]{0,4}) {
                    near(pose.uniforms[foot+1]-FootPlacement.sole(pose.uniforms[foot+3]),
                        0,.075f,"shoe at current storey");
                }
            }
        }
        Runner r = at(w,-6,20,2.55f);
        near(FootPlacement.ground(w,r,0,0,0),2.55f,.10f,"shoe on ramp");
    }

    private static void jumpUnder(World w, float x) {
        Runner r = at(w,x,41,0);
        r.jump();
        float peak=0;
        for (int i=0;i<180;i++) {
            r.step(0,0,DT);
            peak=Math.max(peak,r.y);
            near(r.x,x,.002f,"ceiling contact does not shift the body sideways");
        }
        near(peak,2.39f-Runner.STANDING_HEIGHT,.02f,"jump stopped under overhang");
        near(r.y,0,.002f,"jump returns to floor");
    }

    private static void galleryDrop(World w, float z, float landingY) {
        Runner r = at(w,-3,z,TOP);
        boolean airborne=false;
        for (int i=0;i<340;i++) {
            r.step(r.x<.4f?.49f:0,0,DT);
            airborne|=!r.grounded;
        }
        require(airborne && r.grounded,"fell through gallery opening");
        near(r.y,landingY,.006f,"caught nearest floor");
    }

    private static void planter(World w) {
        Runner r = at(w,-13.95f,33,0);
        r.jump(1,0);
        boolean landed=false,leftEdge=false;
        float shift=0;
        for (int i=0;i<350;i++) {
            float x=r.x,z=r.z;
            r.step(landed?.60f:0,0,DT);
            shift=Math.max(shift,(float)Math.hypot(r.x-x,r.z-z));
            landed|=r.grounded&&Math.abs(r.y-.72f)<.003f;
            leftEdge|=landed&&!r.grounded;
        }
        require(landed&&leftEdge&&r.grounded&&shift<.06f,"planter landing and exit, largest shift " + shift);
        near(r.y,0,.003f,"walked off to ground");
    }

    private static void vehicles(World w) {
        for (RideSystem.Kind kind : new RideSystem.Kind[]{RideSystem.Kind.BICYCLE,RideSystem.Kind.SCOOTER,RideSystem.Kind.CAR}) {
            RideSystem rides = new RideSystem(w);
            RideSystem.Vehicle vehicle = rides.vehicles[kind.ordinal()];
            for (RideSystem.Vehicle other : rides.vehicles) {
                other.x=other==vehicle?0:6+5*other.kind.ordinal();
                other.z=-7; other.heading=(float)Math.PI; other.settle(w);
            }
            Runner r = at(w,0,-7,0);
            require(rides.interact(r)&&rides.active==vehicle,"mount on street " + kind);
            if(kind==RideSystem.Kind.BICYCLE){
                for(int i=0;i<850&&vehicle.z<4;i++)rides.step(r,0,.45f,false,DT);
                require(w.interiorAt(vehicle.x,vehicle.z)&&vehicle.z>=4,"bicycle enters the open ground-floor doorway");
                for(int i=0;i<120;i++)rides.step(r,0,0,true,DT);
                require(rides.interact(r)&&rides.active==null&&w.interiorAt(r.x,r.z),"bicycle dismount on F1");
                require(rides.interact(r)&&rides.active==vehicle,"bicycle remount on F1");
                continue;
            }
            for (int i=0;i<600;i++) rides.step(r,0,1,false,DT);
            require(vehicle.z>-7&&Math.abs(vehicle.speed)<.001f&&!w.interiorAt(vehicle.x,vehicle.z),
                "vehicle stops at entry " + kind);
            require(rides.interact(r)&&rides.active==null,"dismount at entry " + kind);
            require(rides.nearby(at(w,0,.35f,0))==null,"cannot mount from inside " + kind);
            float z=vehicle.z;
            float[] save={-1,rides.vehicles[0].x,-7,(float)Math.PI,rides.vehicles[1].x,-7,(float)Math.PI,
                    rides.vehicles[2].x,-7,(float)Math.PI};
            save[2+kind.ordinal()*3]=3;
            rides.restore(save,r);
            near(vehicle.z,z,.001f,"reject persisted vehicle indoors " + kind);
        }
    }

    public static void main(String[] args) throws Exception {
        World w=fixture(true);
        queries(w,fixture(false));
        route(w);
        feet(w);
        jumpUnder(w,11.5f);
        jumpUnder(w,-10);
        galleryDrop(w,41,MIDDLE);
        galleryDrop(w,51,0);
        planter(w);
        vehicles(w);
        System.out.println("Interior: street, three decks, two-way ramps, feet, ceilings, planter, drops, vehicles OK");
    }
}
