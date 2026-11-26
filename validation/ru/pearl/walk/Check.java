package ru.pearl.walk;
public class Check {
 static void check(boolean x,String msg){if(!x)throw new AssertionError(msg);}
 static void boundary(World world){
  int tested=0;
  for(int i=2;i<world.boundary.length;i+=2){
   float ax=world.boundary[i-2],az=world.boundary[i-1],bx=world.boundary[i],bz=world.boundary[i+1];
   float length=(float)Math.hypot(bx-ax,bz-az),nx=(bz-az)/length,nz=(ax-bx)/length;
   if(!World.inside(world.boundary,(ax+bx)*.5f+nx,(az+bz)*.5f+nz)){nx=-nx;nz=-nz;}
   for(float t:new float[]{.5f,.25f,.75f,.1f,.9f}){
    float edgeX=ax+(bx-ax)*t,edgeZ=az+(bz-az)*t,x=edgeX+nx*2,z=edgeZ+nz*2;
    World.Contact contact=new World.Contact();
    if(!world.walkable(x,z)||world.contact(x,z,.29f,world.floor(x,z)+.17f,contact))continue;
    Runner runner=new Runner(world);runner.x=x;runner.z=z;runner.y=world.floor(x,z);
    for(int tick=0;tick<480;tick++){
     runner.step(-nx,-nz,1f/120);
     check(World.inside(world.boundary,runner.x,runner.z)&&!World.near(world.boundary,runner.x,runner.z,.279f),
         "district boundary penetration on edge "+(i/2-1));
    }
    float distance=(runner.x-edgeX)*nx+(runner.z-edgeZ)*nz;
    check(distance<.31f,"did not reach district boundary on edge "+(i/2-1)+": "+distance);
    tested++;break;
   }
  }
  check(tested>=4,"not enough clear district boundary approaches: "+tested);
 }
 public static void main(String[] args)throws Exception{
  World world=new World(new android.content.Context());Runner r=new Runner(world);
  check(world.walkable(r.x,r.z),"spawn");float z=r.z;
  for(int i=0;i<120;i++)r.step(0,-1,1f/120);
  float accelerationDistance=z-r.z;
  check(accelerationDistance>3.0f&&accelerationDistance<4.2f&&Math.abs(r.vz+5.1)<.11,
      "contact-limited acceleration: "+accelerationDistance+" m / "+r.vz+" m/s");float start=r.z;
  for(int i=0;i<100;i++)r.step(0,0,1f/120);
  check(Math.abs(r.vz)<.001&&start-r.z<1.4,"braking");
  r.jump();float peak=0;int ticks=0;boolean compressed=false;
  for(int i=0;i<200;i++){r.step(0,0,1f/120);peak=Math.max(peak,r.y);if(!r.grounded)ticks++;if(r.compression>.20)compressed=true;if(i==12)r.jump();}
  check(peak>1.09&&peak<1.2&&r.jumps==1&&compressed&&r.grounded,"jump and landing");
  r.x=-8;r.z=480;r.y=0;r.grounded=true;boolean down=false;float tilt=0;
  for(int i=0;i<600;i++){r.step(0,-1,1f/120);down|=r.fallen;tilt=Math.max(tilt,r.tip);check(world.walkable(r.x,r.z),"wall penetration");if(down&&!r.fallen)break;}
  check(down&&!r.fallen&&tilt>1.0&&r.impacts>0,"fall and recovery");
  boundary(world);
  System.out.printf("Simulation passed. First-second travel %.3f m; jump peak %.2f m, air %.2f s, impact %.1f degrees, limits OK.%n",accelerationDistance,peak,ticks/120.,tilt*180/Math.PI);
 }
}
