package ru.pearl.walk;
public class Check {
 static void check(boolean x,String msg){if(!x)throw new AssertionError(msg);}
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
  r.x=84;r.z=478;r.vx=r.vz=0;
  for(int i=0;i<600;i++)r.step(1,0,1f/120);
  check(r.x<85&&world.walkable(r.x,r.z),"boundary");
  System.out.printf("Simulation passed. First-second travel %.3f m; jump peak %.2f m, air %.2f s, impact %.1f degrees, limits OK.%n",accelerationDistance,peak,ticks/120.,tilt*180/Math.PI);
 }
}
