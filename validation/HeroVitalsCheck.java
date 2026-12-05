package ru.pearl.walk;

public final class HeroVitalsCheck {
    private static void require(boolean condition,String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    public static void main(String[] args)throws Exception {
        HeroVitals player=new HeroVitals();
        require(player.health()==100&&player.alive(),"fresh game starts at full health");
        require(!player.damage(0)&&player.damage(18)&&player.health()==82,"only positive contacts count");
        player.advance(.60f);
        require(!player.damage(40)&&player.health()==82,"concurrent contacts respect player grace");
        player.advance(.03f);
        require(player.damage(100)&&player.health()==0&&!player.alive(),"health reaches zero once");
        player.advance(10f);
        require(!player.damage(20),"a downed player takes no additional damage");

        World world=new World(new android.content.Context());
        Runner runner=new Runner(world);
        float x=runner.x,z=runner.z;
        runner.collapseAwayFrom(x,z-1f);
        for(int i=0;i<240;i++)runner.stepOnFoot(1f,1f,1f,1f,1f/120f);
        require(runner.fallen&&runner.speed<.01f,"a downed player stays down with the stick held");
        require(Math.hypot(runner.x-x,runner.z-z)<.1,"defeat doesn't walk the player away");

        player.restore(Integer.MIN_VALUE);
        require(!player.alive(),"restored defeat remains down");
        player.respawn();
        require(player.health()==100&&!player.damage(20),"restart grants a short safe interval");
        player.advance(1.7f);
        require(player.damage(20)&&player.health()==80,"health can be lost after spawn grace");
        player.restore(player.health());
        require(player.health()==80&&player.damage(20),"saved health persists without a permanent shield");
        System.out.println("Health, contact grace, persistent defeat and spawn recovery passed");
    }
}
