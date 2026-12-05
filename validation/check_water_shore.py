"""Exercise shoreline entry, clearance and recovery on packaged district geometry."""

import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import urllib.request

from check_water_quality import ROOT, JAVA, SOURCES, JSON_SHA256, JSON_URL, jdk


TEST = r'''
package ru.pearl.walk;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class WaterShoreCheck {
    private static final float DT = 1f / 120f;
    private final World world;
    private final WaterSystem water;
    private final RideSystem rides;
    private final Runner runner;

    private WaterShoreCheck(World world, float x, float z) throws Exception {
        this.world = world;
        rides = new RideSystem(world);
        water = new WaterSystem(world,world.waterData,rides::overlapsVehicles);
        runner = new Runner(world);
        runner.x = x; runner.z = z; runner.y = world.floor(x,z);
        require(world.walkable(x,z,runner.y), "invalid dry starting point " + x + "," + z);
    }

    private static void require(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private void step(float dx, float dz) {
        float x = runner.x, y = runner.y, z = runner.z;
        if (!water.step(runner,dx,dz,DT)) {
            runner.step(dx,dz,DT);
            rides.guardWalker(runner,x,z);
        }
        require(Math.hypot(runner.x-x,runner.z-z)<.084 && Math.abs(runner.y-y)<.18,
                "discontinuous shoreline step at " + runner.x + "," + runner.y + "," + runner.z);
        require(Float.isFinite(runner.y), "non-finite player height");
    }

    private boolean aim(float tx, float tz, float power) {
        float dx=tx-runner.x, dz=tz-runner.z;
        float dist=(float)Math.hypot(dx,dz);
        if (dist < .12f) return true;
        step(dx/dist*power,dz/dist*power);
        return false;
    }

    private void enter(String name, float x, float z, boolean jump) throws Exception {
        if (jump) {
            float dx=x-runner.x, dz=z-runner.z, dist=(float)Math.hypot(dx,dz);
            for (int i=0;i<45;++i) step(dx/dist*.7f,dz/dist*.7f);
            require(runner.grounded,"jump should launch from solid ground");
            runner.jump(dx/dist,dz/dist);
            require(runner.jumps==1,"jump attempt at " + name);
        }
        boolean savedCrossing=false;
        for (int i=0;i<1400;++i) {
            if (aim(x,z,.69f)&&water.swimming()) break;
            if (!savedCrossing&&water.ownsRunner()&&!water.swimming()&&!water.wading()&&runner.y>water.level()+.3f) {
                float[] save=water.snapshot();
                WaterSystem copy=new WaterSystem(world,world.waterData);
                Runner resumed=new Runner(world);
                require(copy.restore(save,resumed)&&copy.ownsRunner(),"restore pending shore entry " + name);
                require(Math.hypot(resumed.x-runner.x,resumed.z-runner.z)<.002f
                        &&Math.abs(resumed.y-runner.y)<.002f,"restored shore entry position " + name);
                float[] obstructed=save.clone();
                obstructed[19]=obstructed[18]; obstructed[20]=obstructed[21];
                require(!copy.restore(obstructed,resumed),"shore entry save accepted a dry target");
                for (int t=0;t<240&&!copy.swimming();t++) copy.step(resumed,0,0,DT);
                require(copy.swimming(),"restored shore entry reaches water " + name);
                savedCrossing=true;
            }
        }
        require(water.swimming()&&!runner.grounded&&runner.y<water.level()
                        &&Math.hypot(x-runner.x,z-runner.z)<.23f,
                name + " did not reach the river at " + runner.x + "," + runner.y + "," + runner.z);
        if (jump) require(savedCrossing,"airborne crossing was not observable " + name);
        System.out.println(name + " shore entry passed at " + runner.x + "," + runner.z);
    }

    private void exit(float x,float z) throws Exception {
        boolean reloaded=false;
        for (int i=0;i<1400;++i) {
            if (aim(x,z,.64f)&&!water.ownsRunner()) break;
            if (!reloaded&&water.snapshot()[1]==7) {
                WaterSystem copy=new WaterSystem(world,world.waterData,rides::overlapsVehicles);
                Runner restored=new Runner(world);
                require(copy.restore(water.snapshot(),restored)&&Math.abs(restored.y-runner.y)<.002f,
                        "restore low shore climb partway through");
                for (int t=0;t<230&&copy.ownsRunner();t++) copy.step(restored,0,0,DT);
                require(!copy.ownsRunner()&&world.walkable(restored.x,restored.z,restored.y),"reloaded climb reaches dry ground");
                reloaded=true;
            }
        }
        require(!water.ownsRunner()&&runner.grounded&&world.walkable(runner.x,runner.z,runner.y)
                &&Math.hypot(x-runner.x,z-runner.z)<.25f,"failed to climb onto the low shore");
        require(reloaded,"low shore climb state observed");
        System.out.println("Low shore exit returns to grounded movement");
    }

    private void occupiedExit(float dryX,float dryZ) throws Exception {
        float[] state=water.snapshot();
        float x=runner.x,z=runner.z;
        for (int i=0;i<1000&&water.ownsRunner();i++) aim(dryX,dryZ,.64f);
        require(!water.ownsRunner(),"free exit required before testing a vehicle obstruction");
        float landingX=runner.x,landingZ=runner.z;
        for (boolean occupied:new boolean[]{false,true}) {
            WaterShoreCheck test=new WaterShoreCheck(world,dryX,dryZ);
            require(test.water.restore(state,test.runner),"restore low bank swimmer");
            RideSystem.Vehicle bike=test.rides.vehicles[0];
            bike.x=landingX-.14f; bike.z=landingZ; bike.heading=0;
            bike.settle(world);
            require(test.rides.fits(bike,bike.x,bike.z,bike.heading),"bike fits on the dry bank");
            if (occupied) test.rides.active=bike;
            for (int t=0;t<850&&test.water.ownsRunner();t++) test.aim(dryX,dryZ,.64f);
            require(test.water.ownsRunner() || bike.gap2(test.runner.x,test.runner.z)>=Runner.RADIUS*Runner.RADIUS,
                    "shore exit landed inside a " + (occupied?"mounted":"parked") + " vehicle");
        }
        require(water.restore(state,runner)&&Math.abs(runner.x-x)<.001f&&Math.abs(runner.z-z)<.001f,
                "restore water before checking the unobstructed exit");
        System.out.println("Parked and mounted bicycles cannot trap the swimmer's dry exit");
    }

    private void rescueAtLocalBank(float startX,float startZ,float wetX,float wetZ) throws Exception {
        float dx=wetX-startX,dz=wetZ-startZ,d=(float)Math.hypot(dx,dz);
        require(world.floor(startX,startZ)-water.level()>3,"high-bank rescue fixture");
        for (int i=0;i<180;i++) aim(startX,startZ,.64f);
        require(water.swimming(),"swimmer climbed a sheer wall");
        float[] save=water.snapshot();
        save[9]=.0001f;
        WaterSystem reload=new WaterSystem(world,world.waterData);
        Runner r=new Runner(world);
        require(reload.restore(save,r),"restore remote river swimmer");
        reload.step(r,dx/d,dz/d,DT);
        require(!reload.ownsRunner()&&r.grounded&&world.walkable(r.x,r.z,r.y)
                &&Math.hypot(r.x-startX,r.z-startZ)<2.2f,"fatigue rescue crossed to another channel or lost the local bank");
        for (int i=0;i<100;i++) {
            if (!reload.step(r,dx/d,dz/d,DT)) r.step(dx/d,dz/d,DT);
            require(!reload.ownsRunner(),"held stick re-entered immediately after rescue");
        }
        System.out.println("Remote swimmer save, fatigue, bank rescue and re-entry guard passed");
    }

    private static void guardedBridge(World w) throws Exception {
        WaterShoreCheck bridge=new WaterShoreCheck(w,618.6f,-356f);
        float y=bridge.runner.y;
        for (int i=0;i<340;i++) {
            bridge.step(.68f,0);
            require(!bridge.water.ownsRunner()&&bridge.runner.x<620.5f,
                    "baked bridge deck or rail incorrectly opened to water");
        }
        require(bridge.runner.x>619.1f&&bridge.runner.grounded&&Math.abs(bridge.runner.y-y)<.08f,
                "baked bridge walker did not reach the rail at deck level");
        System.out.println("Valaam deck remains walkable and its river-facing rail blocks entry");
    }

    private void waterCamera(float dryX,float dryZ) {
        float level=water.level(), x=runner.x, z=runner.z;
        require(GroundRelief.height(x,z)>level+3,
                "camera case must use an outer bank with the historic terrain fallback");
        ChaseCamera.Floor floor=(px,pz)->water.cameraFloor(px,pz,GroundRelief.height(px,pz));
        require(Math.abs(floor.at(x,z)-level)<.001f,"wet camera clearance must use the river plane");
        require(floor.at(dryX,dryZ)==GroundRelief.height(dryX,dryZ),"camera changed the dry bank floor");
        ChaseCamera camera=new ChaseCamera();
        camera.place(water::cameraSolid,floor,x,level+.58f,z,1,-.25f,0,3.85f,1f/60);
        require(Math.abs(camera.targetY-level-.58f)<.001f && Math.abs(camera.eyeY-level-.25f)<.002f,
                "open-water camera target and eye clearance must stay by the swimmer");
        camera.place(water::cameraSolid,floor,x,level+.58f,z,-1,0,0,3.85f,1f/60);
        require(camera.distance>1.2f&&camera.distance<2.8f && camera.eyeY<level+.8f &&
                !water.cameraSolid(camera.eyeX,camera.eyeZ,ChaseCamera.RADIUS,camera.eyeY),
                "camera should retract at the high dry shore rather than lift through it");
        System.out.println("Dry shore and low river camera clearance passed");
    }

    public static void main(String[] args) throws Exception {
        Context context=args.length==0?new Context():new Context(){
            @Override public AssetManager getAssets(){return new AssetManager(){
                @Override public InputStream open(String name)throws IOException{
                    if(!name.equals("world.json"))throw new IOException(name);
                    return Files.newInputStream(Path.of(args[0]));
                }
            };}
        };
        World w=new World(context);
        require(w.waterData!=null&&w.waterData.has("surfaceAreas"),"map is missing the expanded playable water mask");
        WaterShoreCheck low=new WaterShoreCheck(w,-60.762f,221.450f);
        low.enter("West Matisov low",-56.662f,221.456f,false);
        low.occupiedExit(-60.762f,221.450f);
        low.exit(-60.762f,221.450f);
        WaterShoreCheck seam=new WaterShoreCheck(w,-60.689f,170.450f);
        seam.enter("Matisov past old seam",-56.589f,170.456f,false);
        for (int i=0;i<1000&&seam.runner.z>167f;i++)seam.aim(-56.589f,166.5f,.70f);
        require(seam.water.swimming()&&seam.runner.z<167f,"uninterrupted swim across the old water seam");
        WaterShoreCheck high=new WaterShoreCheck(w,-60.615f,110.047f);
        high.enter("North Matisov jump",-56.515f,110.052f,true);
        WaterShoreCheck east=new WaterShoreCheck(w,752.438f,275.317f);
        east.enter("West Duderhof",756.538f,275.325f,false);
        east.waterCamera(752.438f,275.317f);
        east.rescueAtLocalBank(752.438f,275.317f,756.538f,275.325f);
        WaterShoreCheck north=new WaterShoreCheck(w,322.014f,-349.535f);
        north.enter("North channel",322.010f,-345.435f,false);
        require(north.water.boardCount()==2,"existing two SUPs preserved");
        guardedBridge(w);
    }
}
'''


def main():
    with tempfile.TemporaryDirectory() as scratch:
        tmp = Path(scratch)
        jar = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else tmp / 'json.jar'
        if len(sys.argv) == 1:
            urllib.request.urlretrieve(JSON_URL, jar)
        if hashlib.sha256(jar.read_bytes()).hexdigest() != JSON_SHA256:
            raise ValueError('Expected org.json:json:20240303')
        source = tmp / 'WaterShoreCheck.java'
        source.write_text(TEST, encoding='utf-8')
        stubs = sorted((ROOT / 'validation/android').rglob('*.java'))
        subprocess.run([jdk('javac'), '-encoding', 'UTF-8', '-cp', str(jar), '-d', str(tmp),
                        *map(str, stubs), *(str(JAVA / path) for path in (*SOURCES, 'ChaseCamera.java')),
                        str(source)], cwd=ROOT, check=True)
        subprocess.run([jdk('java'), '-cp', os.pathsep.join((str(tmp), str(jar))),
                        'ru.pearl.walk.WaterShoreCheck', *sys.argv[2:]], cwd=ROOT, check=True)


if __name__ == '__main__':
    main()
