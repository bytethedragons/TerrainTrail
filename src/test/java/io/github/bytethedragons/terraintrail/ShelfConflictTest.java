package io.github.bytethedragons.terraintrail;

import java.util.*;
import static io.github.bytethedragons.terraintrail.AutoTrail.*;
import io.github.bytethedragons.terraintrail.Route.P;
import io.github.bytethedragons.terraintrail.Route.Step;

final class ShelfConflictTest {
    static final P PIVOT=new P(375,5,-159), SHOULDER=new P(375,3,-160), OTHER=new P(375,5,-158);
    static void yes(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static int base(int x,int y,int z,boolean loop){
        if(y<=-20)return ROCK;
        if(y>=5)return AIR;
        if(x==375&&z==-159)return AIR;
        if(x==375&&z==-160)return y==4?AIR:ROCK;
        if(x==375&&z==-161)return ROCK;
        if(x==375&&z==-158)return y==4?AIR:ROCK;
        if(loop&&x==376&&(z==-159||z==-160))return y==4?AIR:LOCKED;
        if(loop&&x==376&&z==-161)return ROCK;
        return LOCKED;
    }
    static void test(boolean alternate){
        var solver=new AutoTrail((x,y,z)->base(x,y,z,alternate),-64,100,3,12,true,true);
        var centre=solver.fit(PIVOT);
        yes(centre!=NO&&!centre.spur().isEmpty(),"pivot needs a lateral support");
        var proposed=new LinkedHashMap<Long,Tile>();
        proposed.put(key(PIVOT),new Tile(PIVOT,0,0,0,centre.bottom(),centre.top()));
        proposed.put(key(SHOULDER),new Tile(SHOULDER,0,0,1,3,6));
        proposed.put(key(OTHER),new Tile(OTHER,0,0,1,5,8));
        yes(solver.shelf(PIVOT,q->interferes(q,proposed))==null,"reproduces old rejection");
        var result=solver.reconcile(List.of(new Step(PIVOT,0,0)),List.of(PIVOT),proposed,Set.of());
        yes(result.deck().stream().anyMatch(a->a.p().equals(PIVOT)),"centre kept");
        yes(result.deck().stream().anyMatch(a->a.p().equals(OTHER)),"opposite shoulder kept");
        if(alternate){
            yes(solver.alternateShelf(PIVOT,q->interferes(q,proposed))!=null,"finds a bent buttress");
            var bent=solver.alternateShelf(PIVOT,q->q.z()>=-158||interferes(q,proposed));
            yes(bent!=null&&bent.blocks().stream().anyMatch(q->q.x()==376&&q.z()==-160),"takes the bent route when the other side is closed");
        }else yes(result.missing()==1,"only the interfering shoulder is removed");
        var deck=new HashMap<Long,Tile>();for(var t:result.deck())deck.put(key(t.p()),t);
        yes(result.rock().keySet().stream().noneMatch(q->interferes(q,deck)),"no headroom/floor collision");
        yes(result.rockAnchors().stream().allMatch(q->!interferes(q,deck)&&solver.read(q.x(),q.y(),q.z())==ROCK),"solid anchors not excavated");
        System.out.println("SHELF PROOF OK: "+(alternate?"bent support avoids headroom":"keeps centre and clear shoulder, narrows locally"));
    }
    public static void main(String[] args){test(false);test(true);}
}
