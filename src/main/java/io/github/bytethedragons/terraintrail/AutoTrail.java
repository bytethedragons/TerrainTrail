package io.github.bytethedragons.terraintrail;
import java.util.*;
import io.github.bytethedragons.terraintrail.Route.P;
import io.github.bytethedragons.terraintrail.Route.Step;

/** Bounded, deterministic search on supported walkable cells. The probe never writes terrain. */
final class AutoTrail {
    static final int AIR=0, HERB=1, ROCK=2, LOOSE=3, LOCKED=4, WET=5, OUT=6, LOWER=7, UPPER=8, WATER=9, PAVED=10, LAVA=11;
    static final int[][] DIR={{1,0},{-1,0},{0,1},{0,-1}};
    interface Probe {int read(int x,int y,int z);}
    record Fit(int cost,int bottom,int top,List<P> spur,boolean paved) {
        Fit(int cost,int bottom,int top){this(cost,bottom,top,List.of(),false);}
        Fit(int cost,int bottom,int top,List<P> spur){this(cost,bottom,top,spur,false);}
    }
    record Tile(P p,int dx,int dz,int lateral,int bottom,int top,boolean paved,boolean half) {
        Tile(P p,int dx,int dz,int lateral,int bottom,int top,boolean paved){this(p,dx,dz,lateral,bottom,top,paved,false);}
        int height(){return TrailProfile.height(p.y(),half);}
        Tile(P p,int dx,int dz,int lateral,int bottom,int top){this(p,dx,dz,lateral,bottom,top,false,false);}
    }
    record Shelf(P anchor,List<P> blocks,int reach) {}
    record Layout(List<Step> path,List<Tile> deck,List<P> anchors,int missing,Map<P,P> rock,Set<P> rockAnchors,int shelves,int reroutes) {}
    record Node(P p,Node prev,int cost,int rank,int dir,int rise,int serial) {}
    static final Fit NO=new Fit(-1,0,0);
    final int low,high,depth,radius;
    static final int SHELF_REACH=8;
    final Probe probe;
    final boolean stairs,curve;
    private TrailProfile profile=TrailProfile.STAIRS;
    AutoTrail profile(TrailProfile mode){profile=mode;return this;}
    int expanded,reads,serial;
    final Map<Long,byte[]> columns=new HashMap<>();
    final Map<P,Fit> fits=new HashMap<>();
    final Map<P,Integer> weights=new HashMap<>();
    final Set<Long> occupied=new HashSet<>();
    final ArrayList<P> path=new ArrayList<>();
    final Set<P> reroute=new HashSet<>();
    boolean unloaded;
    AutoTrail(Probe probe,int low,int high,int width,int depth,boolean stairs,boolean curve){
        this.probe=probe;this.low=low;this.high=high;this.depth=depth;
        this.radius=width/2;this.stairs=stairs;this.curve=curve;
    }
    static long key(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}
    static long key(P p){return key(p.x(),p.z());}
    static int dst(P a,P b){return Math.abs(a.x()-b.x())+Math.abs(a.z()-b.z());}
    static boolean soft(int t){return t==AIR||t==HERB||t==LOWER||t==UPPER;}
    static boolean liquid(int t){return t==WATER||t==LAVA;}
    static boolean fillable(int t){return soft(t)||liquid(t);}
    static boolean soil(int t){return t==ROCK||t==LOOSE;}
    static boolean blocked(int t){return !(soft(t)||soil(t));}
    int read(int x,int y,int z){
        if(y<low||y>=high)return LOCKED;
        long key=key(x,z);
        byte[] column=columns.get(key);
        if(column==null){
            if(columns.size()>15500)throw limit();
            columns.put(key,column=new byte[high-low]);
        }
        int i=y-low;
        if(column[i]==0){
            if(++reads>640000)throw limit();
            int type=probe.read(x,y,z);
            if(type==OUT)unloaded=true;
            column[i]=(byte)(type+1);
        }
        return column[i]-1;
    }
    static IllegalArgumentException limit(){return new IllegalArgumentException("The search area is too large. Split the trail into two sections.");}
    boolean wet(int x,int y,int z){
        for(int[] d:DIR){int t=read(x+d[0],y,z+d[1]);if(t==WET||t==OUT)return true;}
        return read(x,y-1,z)==WET||read(x,y+1,z)==WET;
    }
    Fit fit(P p){
        Fit a=fits.get(p);
        if(a==null){a=inspect(p);fits.put(p,a);}
        return a;
    }
    Fit inspect(P p){
        int x=p.x(),y=p.y(),z=p.z();
        if(y<low+1||y>=high-4)return NO;
        int floor=read(x,y,z);
        // An existing full paved tread is transit only: neither its block nor
        // its clearance may be excavated, decorated, filled or re-surfaced.
        if(floor==PAVED){
            for(int h=y;h<=y+2;h++){
                if(h>y&&read(x,h,z)!=AIR)return NO;
                if(wet(x,h,z))return NO;
                if(h>y)for(int[] d:DIR)if(liquid(read(x+d[0],h,z+d[1])))return NO;
            }
            return new Fit(0,y,y+2,List.of(),true);
        }
        if((blocked(floor)&&!liquid(floor))||wet(x,y,z))return NO;
        int score=liquid(floor)?2:soft(floor)?3:0;
        int anchor=y-1;
        while(anchor>=low&&fillable(read(x,anchor,z))){
            if(wet(x,anchor,z))return NO;
            if(y-anchor>depth)break;
            score+=liquid(read(x,anchor,z))?1:3;
            anchor--;
        }
        boolean supported=y-anchor<=depth && soil(read(x,anchor,z));
        int top=y+3;
        for(int h=y+1;h<=top;h++){
            int t=read(x,h,z);
            if(blocked(t))return NO; // Do not make a footway with liquid above the walking surface.
            // A free liquid beside headroom could flow into the path.
            for(int[] d:DIR)if(liquid(read(x+d[0],h,z+d[1])))return NO;
            if(t==AIR)continue;
            if(wet(x,h,z))return NO;
            if(t==LOWER&&h==top&&read(x,h+1,z)==UPPER)top++;
            score+=soil(t)?6:1;
        }
        // Keep a roof under a natural overhang. Never undermine a structure or falling terrain.
        if(read(x,top,z)!=AIR){
            int above=read(x,top+1,z);
            if(above==LOOSE||blocked(above))return NO;
            if(above==ROCK)score+=16;
        }
        if(supported)return new Fit(score,anchor+1,top);
        if(liquid(floor))return NO;
        Shelf spur=shelf(p,k->false);
        if(spur==null)return NO;
        return new Fit(9+2*spur.reach(),y,top,spur.blocks());
    }
    // A diagonal buttress in section: each block touches the next face-to-face,
    // from the lip under the walking surface to solid, exposed native rock.
    // Try shallow and steep profiles; never anchor in gravel, builds or fluids.
    Shelf shelf(P p,java.util.function.Predicate<P> reserved) {
        int y=p.y()-1;
        Shelf best=null;
        if(!stoneSpace(p.x(),y,p.z())||reserved.test(new P(p.x(),y,p.z())))return null;
        for(int[] d:DIR)for(int profile=0;profile<3;profile++){
            ArrayList<P> blocks=new ArrayList<>();
            int x=p.x(),z=p.z(),h=y;
            blocks.add(new P(x,h,z));
            for(int r=1;r<=SHELF_REACH;r++){
                if(best!=null&&best.reach()<=r)break;
                x+=d[0];z+=d[1];
                P q=new P(x,h,z);
                int t=read(x,h,z);
                if(reserved.test(q))break;
                if(t==ROCK){best=new Shelf(q,List.copyOf(blocks),r);break;}
                if(!stoneSpace(x,h,z))break;
                blocks.add(q);
                // Descend close to the cliff; alternating rates avoid a flat platform.
                boolean drop=profile==0 ? r%3!=1 : profile==1 ? r%2==0 : r%3==0;
                if(drop){
                    P below=new P(x,--h,z);
                    if(reserved.test(below))break;
                    if(read(x,h,z)==ROCK){best=new Shelf(below,List.copyOf(blocks),r);break;}
                    if(!stoneSpace(x,h,z))break;
                    blocks.add(below);
                }
            }
        }
        return best;
    }
    Shelf alternateShelf(P p,java.util.function.Predicate<P> reserved) {
        Shelf direct=shelf(p,reserved);
        if(direct!=null)return direct;
        P root=new P(p.x(),p.y()-1,p.z());
        if(reserved.test(root)||!stoneSpace(root.x(),root.y(),root.z()))return null;
        record Arm(P p,Arm previous,int length) {}
        var queue=new ArrayDeque<Arm>();
        var seen=new HashSet<P>();
        queue.add(new Arm(root,null,0));seen.add(root);
        while(!queue.isEmpty()){
            Arm arm=queue.remove();
            P a=arm.p();
            for(int i=0;i<5;i++){
                P q=i==4?new P(a.x(),a.y()-1,a.z()):
                    new P(a.x()+DIR[i][0],a.y(),a.z()+DIR[i][1]);
                if(dst(root,q)>SHELF_REACH||root.y()-q.y()>5||reserved.test(q)||!seen.add(q))continue;
                int t=read(q.x(),q.y(),q.z());
                if(t==ROCK){
                    var blocks=new ArrayList<P>();
                    for(Arm b=arm;b!=null;b=b.previous())blocks.add(b.p());
                    return new Shelf(q,List.copyOf(blocks.reversed()),dst(root,q));
                }
                if(arm.length()<SHELF_REACH+4&&stoneSpace(q.x(),q.y(),q.z()))queue.add(new Arm(q,arm,arm.length()+1));
            }
        }
        return null;
    }
    boolean stoneSpace(int x,int y,int z){
        int t=read(x,y,z);
        return (t==AIR||t==HERB)&&!wet(x,y,z);
    }
    int weight(P p){
        if(reroute.contains(p))return -1;
        Integer cached=weights.get(p);
        if(cached!=null)return cached;
        Fit a=fit(p);
        if(a==NO)return -1;
        int n=0;
        if(radius>0)for(int[] d:DIR){
            Fit side=fit(new P(p.x()+d[0],p.y(),p.z()+d[1]));
            n+=side==NO?23:Math.min(16,side.cost());
        }
        int w=a.cost()+(n+4)/8;
        weights.put(p,w);return w;
    }
    P start(P target){
        if(!reroute.contains(target)&&fit(target)!=NO)return target;
        P best=null;int score=Integer.MAX_VALUE;
        for(int r=0;r<=5;r++){
            for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++)if(Math.abs(x)+Math.abs(z)==r)
                for(int y=-4;y<=4;y++){
                    P p=new P(target.x()+x,target.y()+y,target.z()+z);
                    int cost=weight(p);
                    if(cost<0)continue;
                    int rank=cost+44*r+28*Math.abs(y);
                    if(rank<score){score=rank;best=p;}
                }
            if(score<44*(r+1))break;
        }
        if(best==null)throw failure(1,target);
        return best;
    }
    IllegalArgumentException failure(int i,P b){
        return new IllegalArgumentException("Point "+i+" near "+b.x()+", "+b.y()+", "+b.z()+
                (unloaded?" • Part of the area is unavailable. Move closer to load the chunks.":" • No walkable route or usable rock support nearby."));
    }
    static int estimate(P p,P target){
        int h=Math.abs(p.y()-target.y());
        return Math.max(dst(p,target),h)*20+h*4;
    }
    // Distinct approach states allow a flat landing before switching from ascent to descent.
    record Visit(P pos,boolean ascending) {}
    boolean inChain(Node n,int x,int z){
        for(;n!=null;n=n.prev())if(n.p().x()==x&&n.p().z()==z)return true;
        return false;
    }
    void link(P b,int index,P before,P following){
        link(b,index,before,following,curve);
    }
    void link(P b,int index,P before,P following,boolean organic){
        P a=path.getLast();
        int len=dst(a,b),rise=Math.abs(a.y()-b.y());
        if(len==0&&rise<=1)return;
        if(path.size()+Math.max(len,rise)>759)throw limit();
        int margin=Math.min(18,7+Math.max(0,rise-len)/2);
        double vx=b.x()-a.x(),vz=b.z()-a.z(),sq=Math.max(1,vx*vx+vz*vz);
        double length=Math.sqrt(sq),nx=-vz/length,nz=vx/length;
        // Project neighboring legs onto the local normal. Clamp curvature near
        // sharp controls to avoid shortcuts across a cliff or widening hairpins.
        double startSide=0,endSide=0;
        if(organic){
            if(before!=null)startSide=tangentNormal(before,b,nx,nz,length);
            if(following!=null)endSide=tangentNormal(a,following,nx,nz,length);
        }
        int heading=-1,slope=0;
        if(path.size()>1){
            P prev=path.get(path.size()-2);slope=a.y()-prev.y();
            for(int d=0;d<4;d++)if(prev.x()+DIR[d][0]==a.x()&&prev.z()+DIR[d][1]==a.z())heading=d;
        }
        PriorityQueue<Node> queue=new PriorityQueue<>(Comparator.comparingInt(Node::rank).thenComparingInt(Node::serial));
        Map<Visit,Integer> dist=new HashMap<>();
        Node root=new Node(a,null,0,estimate(a,b),heading,slope,serial++);
        queue.add(root);dist.put(new Visit(a,stairs&&slope>0),0);
        boolean exact=!reroute.contains(b)&&fit(b)!=NO&&!occupied.contains(key(b));
        Node best=null;int bestValue=Integer.MAX_VALUE,work=0,stop=Integer.MAX_VALUE;
        while(!queue.isEmpty()){
            Node n=queue.poll();P p=n.p();
            if(n.cost()!=dist.get(new Visit(p,stairs&&n.rise()>0)))continue;
            if(best!=null&&((!exact&&n.rank()>bestValue)||work>=stop))break;
            if(++work>Math.min(23500,4000+len*150)||++expanded>78000)break;
            int gap=dst(p,b),vert=Math.abs(p.y()-b.y());
            if(n!=root&&gap<=4&&vert<=4){
                int value=n.cost()+gap*46+vert*33;
                if(value<bestValue){bestValue=value;best=n;stop=work+(exact?1600:480);}
                if(gap==0&&vert==0){best=n;break;}
            }
            for(int dir=0;dir<4;dir++){
                int x=p.x()+DIR[dir][0],z=p.z()+DIR[dir][1];
                if(occupied.contains(key(x,z))||inChain(n,x,z))continue;
                double t=Math.clamp(((x-a.x())*vx+(z-a.z())*vz)/sq,0,1);
                double ex=x-a.x()-t*vx,ez=z-a.z()-t*vz;
                double off=ex*ex+ez*ez;
                if(off>margin*margin)continue;
                double side=ex*nx+ez*nz;
                double ideal=organic ? t*(1-t)*((1-t)*startSide-t*endSide) : 0;
                double deviation=Math.abs(side-ideal);
                // The old fixed turn surcharge favored long cardinal legs. In
                // Courbe a short, consistent diagonal is preferable to a dogleg.
                int dev=organic?(int)Math.round(4.0*deviation+0.7*deviation*deviation)
                               :(int)Math.round(Math.sqrt(off)*(curve?1.4:2.6));
                double guide=a.y()+(b.y()-a.y())*t;
                for(int dy=-1;dy<=1;dy++){
                    if(stairs&&dy<0&&n.rise()>0)continue;
                    int y=p.y()+dy;
                    if(Math.abs(y-guide)>Math.max(7,rise-len+3))continue;
                    P q=new P(x,y,z);
                    int turn=n.dir()!=-1&&n.dir()!=dir?1:0;
                    int cost=n.cost()+10+dev+(int)Math.abs(y-guide)+turn*(organic?1:curve?4:6)+
                            (dy==0?0:3)+(dy!=n.rise()?2:0)+(turn==1&&(dy!=0||n.rise()!=0)?5:0);
                    Visit k=new Visit(q,stairs&&dy>0);
                    int old=dist.getOrDefault(k,Integer.MAX_VALUE);
                    if(cost>=old||(!exact&&cost>=bestValue))continue;
                    int w=weight(q);
                    if(w<0||cost+w>=old)continue;
                    // The high tile is normally converted to a stair. There
                    // is no stair if the high tile is immutable full paving.
                    if((dy>0&&fit(q).paved())||(dy<0&&fit(p).paved()))continue;
                    cost+=w;
                    dist.put(k,cost);
                    queue.add(new Node(q,n,cost,cost+estimate(q,b),dir,dy,serial++));
                }
            }
        }
        if(best==null){
            // Preserve a viable old-style passage if the tighter guide cannot
            // find one. The guide never relaxes terrain or stair validation.
            if(organic){link(b,index,before,following,false);return;}
            throw failure(index,b);
        }
        ArrayList<P> part=new ArrayList<>();
        for(Node n=best;n!=root;n=n.prev())part.add(n.p());
        for(P q:part.reversed()){path.add(q);occupied.add(key(q));}
        if(path.size()>750)throw limit();
    }
    static double tangentNormal(P a,P b,double nx,double nz,double span){
        double x=b.x()-a.x(),z=b.z()-a.z(),d=Math.hypot(x,z);
        return d<.01?0:Math.clamp((x*nx+z*nz)*span*.72/d,-10.0,10.0);
    }
    P guide(List<P> points,int i){
        P p=points.get(i);
        if(!curve||i==0||i==points.size()-1||read(p.x(),p.y(),p.z())==PAVED)return p;
        P a=points.get(i-1),b=points.get(i+1);
        double l=Math.min(.2,1.35/Math.max(1,dst(a,p))),r=Math.min(.2,1.35/Math.max(1,dst(b,p)));
        return new P((int)Math.round(p.x()+(a.x()-p.x())*l+(b.x()-p.x())*r),p.y(),
                (int)Math.round(p.z()+(a.z()-p.z())*l+(b.z()-p.z())*r));
    }
    static boolean interferes(P q,Map<Long,Tile> deck){
        Tile above=deck.get(key(q));
        // No support may cut off another flight or depend on rock that it excavates.
        return above!=null&&q.y()>=above.p().y()&&q.y()<=above.top();
    }
    static final class ShelfConflict extends IllegalArgumentException {
        final P p;
        ShelfConflict(P p){
            super("Cannot add support without blocking the trail near "+p.x()+", "+p.y()+", "+p.z()+". Move the nearest waypoint closer to the rock face.");
            this.p=p;
        }
    }
    Layout plan(List<P> points){
        if(points.size()<2||points.size()>48)throw new IllegalArgumentException("Mark 2 to 48 waypoints for this trail.");
        ShelfConflict conflict=null;
        for(int attempt=0;attempt<=7;attempt++){
            path.clear();occupied.clear();expanded=0;
            try{return planOnce(points);}
            catch(ShelfConflict ex){conflict=ex;if(!reroute.add(ex.p))throw ex;}
            catch(IllegalArgumentException ex){if(conflict!=null)throw conflict;throw ex;}
        }
        throw conflict;
    }
    private Layout planOnce(List<P> points){
        List<P> anchors=new ArrayList<>();
        P first=start(points.getFirst());path.add(first);occupied.add(key(first));anchors.add(first);
        for(int i=1;i<points.size();i++){
            link(guide(points,i),i+1,i<2?null:guide(points,i-2),i+1>=points.size()?null:guide(points,i+1));
            anchors.add(path.getLast());
        }
        if(path.size()<2)throw new IllegalArgumentException("The waypoints are too close together.");
        List<Step> steps=new ArrayList<>();
        LinkedHashMap<Long,Tile> deck=new LinkedHashMap<>();
        Set<Long> wanted=new HashSet<>();
        for(int i=0;i<path.size();i++){
            P p=path.get(i),a=i==0?p:path.get(i-1),b=i==path.size()-1?p:path.get(i+1);
            P lower=!stairs?p:a.y()<p.y()?a:b.y()<p.y()?b:p;
            int dx=p.x()-lower.x(),dz=p.z()-lower.z();
            steps.add(new Step(p,dx,dz));
        }
        steps=profile.shape(steps,p->fit(p).cost(),p->fit(p).paved());
        for(Step s:steps){
            P p=s.p();Fit f=fit(p);
            deck.put(key(p),new Tile(p,s.dx(),s.dz(),0,f.bottom(),f.top(),f.paved(),s.half()));
        }
        // Allocate the shoulders after fixing the spine. Never replace a centre cell.
        for(int r=1;r<=radius;r++)for(Step s:steps){
            P p=s.p();
            for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++){
                int d=dx*dx+dz*dz;
                if(!TrailProfile.covers(dx,dz,r)||d==0||(r>1&&TrailProfile.covers(dx,dz,r-1)))continue;
                int x=p.x()+dx,z=p.z()+dz;
                long k=key(x,z);wanted.add(k);
                Tile old=deck.get(k);
                if(old!=null&&old.lateral()<=d)continue;
                P q=new P(x,p.y(),z);Fit f=fit(q);boolean half=s.half();
                if((f==NO||f.paved()&&half)&&profile!=TrailProfile.STAIRS&&(s.dx()==0&&s.dz()==0)){
                    int h=TrailProfile.height(p.y(),half);
                    for(int offset:new int[]{1,-1}){
                        int alt=h+offset;P a=new P(x,TrailProfile.floor(alt),z);Fit option=fit(a);
                        if(option!=NO&&(!option.paved()||!TrailProfile.half(alt))){
                            q=a;f=option;half=TrailProfile.half(alt);break;
                        }
                    }
                }
                if(f==NO||f.paved()&&half)continue;
                boolean parallel=dx*s.dx()+dz*s.dz()==0;
                deck.put(k,new Tile(q,!f.paved()&&parallel?s.dx():0,!f.paved()&&parallel?s.dz():0,d,f.bottom(),f.top(),f.paved(),half));
            }
        }
        return reconcile(steps,anchors,deck,wanted);
    }
    // Reserve the selected route first. A shoulder is optional, a walkable
    // centre cell is not. Try full width before sacrificing any shoulder.
    Layout reconcile(List<Step> steps,List<P> anchors,LinkedHashMap<Long,Tile> proposed,Set<Long> wanted){
        var deck=new LinkedHashMap<Long,Tile>(proposed);
        var centre=new LinkedHashMap<Long,Tile>();
        for(Tile tile:proposed.values())if(tile.lateral()==0)centre.put(key(tile.p()),tile);
        var rock=new LinkedHashMap<P,P>();
        var rockAnchors=new LinkedHashSet<P>();
        int shelves=0;
        for(Tile tile:centre.values()){
            if(fit(tile.p()).spur().isEmpty())continue;
            Shelf arm=alternateShelf(tile.p(),q->interferes(q,deck));
            if(arm==null){
                arm=alternateShelf(tile.p(),q->interferes(q,centre));
                if(arm==null)throw new ShelfConflict(tile.p());
                for(P q:arm.blocks())if(interferes(q,deck))deck.remove(key(q));
                if(interferes(arm.anchor(),deck))deck.remove(key(arm.anchor()));
            }
            remember(arm,rock,rockAnchors);shelves++;
        }
        // Inner shoulders before outer shoulders. A removed row may not leave
        // disconnected islands or a ledge two blocks higher across a hairpin.
        var candidates=new ArrayList<>(deck.values().stream().filter(t->t.lateral()!=0)
            .sorted(Comparator.comparingInt(Tile::lateral)).toList());
        var finished=new LinkedHashMap<Long,Tile>(centre);
        // Diagonal corner cells may need a neighboring shoulder before they
        // connect. Retry those cells instead of leaving a notch in the bend.
        for(int pass=0;pass<=radius*2&&!candidates.isEmpty();pass++){
            var delayed=new ArrayList<Tile>();int linked=0;
            for(Tile tile:candidates){
                long k=key(tile.p());
                if(!touchesSurface(tile,finished,profile)){delayed.add(tile);continue;}
                if(!fit(tile.p()).spur().isEmpty()){
                    Shelf arm=alternateShelf(tile.p(),q->interferes(q,deck));
                    if(arm==null){delayed.add(tile);continue;}
                    remember(arm,rock,rockAnchors);shelves++;
                }
                finished.put(k,tile);linked++;
            }
            candidates=delayed;
            if(linked==0&&pass==0){for(Tile tile:delayed)deck.remove(key(tile.p()));break;}
            if(linked==0)break;
            if(pass==radius)for(Tile tile:delayed)deck.remove(key(tile.p()));
        }
        var missing=new HashSet<Long>(wanted);
        missing.addAll(proposed.keySet());
        missing.removeAll(finished.keySet());
        return new Layout(List.copyOf(steps),List.copyOf(finished.values()),List.copyOf(anchors),missing.size(),
            Collections.unmodifiableMap(rock),Collections.unmodifiableSet(rockAnchors),shelves,reroute.size());
    }
    static void remember(Shelf arm,Map<P,P> rock,Set<P> rockAnchors){
        for(P q:arm.blocks())rock.putIfAbsent(q,arm.anchor());
        rockAnchors.add(arm.anchor());
    }
    static boolean touchesSurface(Tile tile,Map<Long,Tile> deck,TrailProfile profile){
        P p=tile.p();
        for(int[] d:DIR){
            Tile join=deck.get(key(p.x()+d[0],p.z()+d[1]));
            if(join==null)continue;
            int delta=Math.abs(tile.height()-join.height());
            if(delta<=1) return true;
            if(delta==2&&profile!=TrailProfile.SLABS){
                Tile higher=tile.height()>join.height()?tile:join;
                Tile lower=higher==tile?join:tile;
                if(higher.dx()==higher.p().x()-lower.p().x()&&higher.dz()==higher.p().z()-lower.p().z())return true;
                // Two adjacent stair treads in the same flight may be
                // approached from either connecting section of the deck.
            }
        }
        return false;
    }
    static boolean touchesDeck(P p,Map<Long,Tile> deck){
        for(int[] d:DIR){
            Tile join=deck.get(key(p.x()+d[0],p.z()+d[1]));
            if(join!=null&&Math.abs(join.p().y()-p.y())<=1)return true;
        }
        return false;
    }
}
