package io.github.bytethedragons.terraintrail;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import io.github.bytethedragons.terraintrail.Route.P;
import io.github.bytethedragons.terraintrail.Route.Step;

public final class ProfileTest {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static int h(Step step){return TrailProfile.height(step.p().y(),step.half());}
    public static void main(String[] args) {
        var bend=List.of(new Step(new P(0,-12,0),0,0),new Step(new P(1,-11,0),1,0),
            new Step(new P(1,-11,1),0,0),new Step(new P(1,-10,2),0,1),
            new Step(new P(1,-9,3),0,1));
        var mixed=TrailProfile.MIXED.shape(bend,p->0,p->false);
        check(mixed.get(1).half()&&mixed.get(1).dx()==0,"half-height corner landing");
        check(mixed.get(3).dz()==1&&!mixed.get(3).half(),"steep climb kept an uphill stair");
        check(TrailProfile.STAIRS.shape(bend,p->0,p->false).equals(bend),"stairs unchanged");
        var raw=new ArrayList<Step>();
        for(int i=0;i<18;i++)raw.add(new Step(new P(i,-12+Math.min(i/2,6),0),0,0));
        for(var line:List.of(raw,raw.reversed())){
            var slab=TrailProfile.SLABS.shape(line,p->0,p->false);
            check(slab.getFirst().p().equals(line.getFirst().p())&&slab.getLast().p().equals(line.getLast().p()),"locked endpoint elevations");
            check(slab.stream().anyMatch(Step::half),"half treads");
            for(int i=1;i<slab.size();i++)check(Math.abs(h(slab.get(i))-h(slab.get(i-1)))<=1,"zero jumps");
        }
        try{
            TrailProfile.SLABS.shape(bend,p->0,p->false);
            throw new AssertionError("excessive slab slope accepted");
        }catch(IllegalArgumentException ex){check(ex.getMessage().contains("longer switchback"),"helpful strict-mode explanation");}
        for(int width:new int[]{1,3,5}){
            int r=width/2;
            for(int i=-3;i<=3;i++)check(TrailProfile.covers(0,i,r)==(Math.abs(i)<=r),"straight width");
            var rules=new AutoTrail((x,y,z)->y<=0?AutoTrail.ROCK:AutoTrail.AIR,-64,192,width,12,false,true)
                .profile(TrailProfile.SLABS);
            var layout=rules.plan(List.of(new P(0,0,0),new P(12,2,0),new P(12,4,12)));
            check(layout.missing()==0,"width "+width+" through a rising turn: "+layout.missing()+" missing");
            var tiles=new HashMap<Long,AutoTrail.Tile>();
            for(var tile:layout.deck())tiles.put(AutoTrail.key(tile.p()),tile);
            for(var step:layout.path())for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++)
                if(TrailProfile.covers(x,z,r))
                    check(tiles.containsKey(AutoTrail.key(step.p().x()+x,step.p().z()+z)),"missing covered tile");
            for(int i=1;i<layout.path().size();i++)check(Math.abs(h(layout.path().get(i-1))-h(layout.path().get(i)))<=1,"grade");
        }
        System.out.println("PROFILE_OK strict slabs uphill/downhill, negative Y, mixed corner, steep stairs, full 1/3/5-wide rising bends");
    }
}
