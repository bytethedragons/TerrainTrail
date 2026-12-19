package io.github.bytethedragons.terraintrail;

import java.util.*;
import static io.github.bytethedragons.terraintrail.AutoTrail.*;
import io.github.bytethedragons.terraintrail.Route.P;

final class CliffTest {
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static AutoTrail search(Probe p,int width){return new AutoTrail(p,-64,192,width,12,true,true);}
    static void proof(AutoTrail.Layout l,Probe terrain){
        var deck=new HashMap<Long,Tile>();
        for(var t:l.deck())deck.put(key(t.p()),t);
        for(var e:l.rock().entrySet()){
            P p=e.getKey(),a=e.getValue();
            check(!AutoTrail.interferes(p,deck),"No rock inside walking space: "+p);
            check(terrain.read(p.x(),p.y(),p.z())==AIR||terrain.read(p.x(),p.y(),p.z())==HERB,"Only replace air and low foliage");
            check(terrain.read(a.x(),a.y(),a.z())==ROCK,"Anchor into rock");
            var q=new ArrayDeque<P>();var seen=new HashSet<P>();q.add(p);seen.add(p);
            boolean anchored=false;
            while(!q.isEmpty()){
                P v=q.remove();
                for(int[] d:new int[][]{{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,-1},{0,0,1}}){
                    P near=new P(v.x()+d[0],v.y()+d[1],v.z()+d[2]);
                    if(near.equals(a)){anchored=true;q.clear();break;}
                    if(l.rock().containsKey(near)&&seen.add(near))q.add(near);
                }
            }
            check(anchored,"Every support is face-connected to its rock anchor");
        }
        for(int i=1;i<l.path().size();i++){
            var a=l.path().get(i-1).p();var b=l.path().get(i).p();
            check(dst(a,b)==1&&Math.abs(a.y()-b.y())<=1,"Continuous walk");
        }
    }
    public static void main(String[] args){
        Probe edge=(x,y,z)->(y<=10)||(z<=0&&y<95)||(x<1||x>=37)&&y<=68?ROCK:AIR;
        List<P> route=List.of(new P(0,68,4),new P(12,69,4),new P(24,70,4),new P(37,71,4));
        for(int width:new int[]{1,3,5}){
            var solver=search(edge,width);
            var l=solver.plan(route);
            proof(l,edge);
            check(l.anchors().equals(route),"Exact points along face");
            check(l.shelves()>20&&l.rock().size()>90,"Uses a genuine suspended section");
            check(l.deck().size()>=(width==1?38:width==3?105:158),"Keeps width on void side");
            check(l.rock().keySet().stream().mapToInt(P::y).min().orElseThrow()>56,"No columns to valley floor");
            check(l.rock().keySet().stream().allMatch(p->p.z()>0),"No rock edits inside the existing cliff");
            System.out.printf("Cliff width %d: %d walk steps, %d ledge cells, %d rocks, %d reads%n",width,l.path().size(),l.shelves(),l.rock().size(),solver.reads);
        }
        Probe mountain=(x,y,z)->y<=-10||(z<=0&&y<160)||(x<1||x>=200)&&y<=3+x*13/20?ROCK:AIR;
        List<P> longRoute=new ArrayList<>();
        for(int x=0;x<=200;x+=10)longRoute.add(new P(x,3+x*13/20,4));
        var ascent=search(mountain,3).plan(longRoute);
        proof(ascent,mountain);
        check(ascent.anchors().equals(longRoute)&&ascent.path().size()==201,"A full 130-block climb with 21 exact controls");
        System.out.printf("Mountain: +130 blocks, %d controls, %d rock supports%n",longRoute.size(),ascent.rock().size());
        var ravine=(Probe)(x,y,z)->(y<=12||(x<=0||x>=11)&&y<=64)?ROCK:AIR;
        var l=search(ravine,3).plan(List.of(new P(-5,64,0),new P(5,64,0),new P(16,64,0)));proof(l,ravine);
        check(l.shelves()>0&&l.path().size()==22,"Cross narrow ravine from both banks");
        Probe ground=(x,y,z)->y<=64?ROCK:AIR;
        check(search(ground,5).plan(List.of(new P(0,64,0),new P(36,64,0))).rock().isEmpty(),"No false corniche on flat route");
        Probe loose=(x,y,z)->z<=0&&y<95?LOOSE:(y<=10?ROCK:AIR);
        var unsupported=search(loose,3);
        check(unsupported.fit(new P(5,64,4))==NO,"Cannot attach corniche to gravity blocks");
        Probe protectedRock=(x,y,z)->z<=0&&y<95?LOCKED:(y<=10?ROCK:AIR);
        check(search(protectedRock,3).fit(new P(5,64,4))==NO,"Cannot attach to protected builds");
        Probe wetCliff=(x,y,z)->z<=0&&y<95?ROCK:z==2&&y>62?WET:AIR;
        check(search(wetCliff,3).fit(new P(5,65,4))==NO,"No sponge/lava workaround");
        Probe nothing=(x,y,z)->y<12?ROCK:AIR;
        check(search(nothing,1).fit(new P(5,64,4))==NO,"Doesn't make a floating path across unsupported air");
        System.out.println("CLIFF PROOF OK: flat, five-block width, double-bank ravine, protected blocks, liquids, true void.");
    }
}
