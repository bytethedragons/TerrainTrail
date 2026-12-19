package io.github.bytethedragons.terraintrail;

import java.util.*;

public final class Route {
    private Route() {}
    public record P(int x, int y, int z) {}
    /** Stair in the higher floor cell, oriented from its lower neighbor uphill. */
    public record Step(P p, int dx, int dz, boolean half) {
        public Step(P p,int dx,int dz){this(p,dx,dz,false);}
    }
    private record V(double x, double y, double z) {
        static V of(P p) { return new V(p.x,p.y,p.z); }
        V mix(V b, double t) { return new V(x+(b.x-x)*t,y+(b.y-y)*t,z+(b.z-z)*t); }
        double dist(V b) { return Math.hypot(b.x-x,b.z-z); }
    }
    private static long key(int x,int z) { return ((long)x<<32) ^ (z&0xffffffffL); }
    private static IllegalArgumentException bad(String s) { return new IllegalArgumentException(s); }
    private static void add(ArrayList<P> out,Set<Long> used,int x,int y,int z) {
        if(!out.isEmpty()) { P last=out.getLast(); if(last.x==x && last.z==z) return; }
        if(!used.add(key(x,z))) throw bad("The route crosses or doubles back on itself. Space the waypoints farther apart around the turn.");
        if(out.size()==750) throw bad("Route too long: 750 cells maximum. Split it into sections.");
        out.add(new P(x,y,z));
    }
    private static void segment(ArrayList<P> out,Set<Long> used,V a,V b) {
        int x=(int)Math.round(a.x),z=(int)Math.round(a.z),ex=(int)Math.round(b.x),ez=(int)Math.round(b.z);
        int sx=Integer.compare(ex,x),sz=Integer.compare(ez,z);
        if(Math.abs((long)ex-x)+Math.abs((long)ez-z)>750) throw bad("Route too long: 750 cells maximum.");
        add(out,used,x,(int)Math.round(a.y),z);
        while(x!=ex || z!=ez) {
            double tx=x==ex?Double.POSITIVE_INFINITY:(x+sx*.5-a.x)/(b.x-a.x);
            double tz=z==ez?Double.POSITIVE_INFINITY:(z+sz*.5-a.z)/(b.z-a.z);
            if(tx<=tz) x+=sx; else z+=sz;
            double t=Math.min(1,Math.max(0,Math.min(tx,tz)));
            add(out,used,x,(int)Math.round(a.y+(b.y-a.y)*t),z);
        }
        out.set(out.size()-1,new P(ex,(int)Math.round(b.y),ez));
    }
    public static List<P> raster(List<P> points,boolean curve) {
        if(points.size()<2) throw bad("Mark at least two waypoints with the wand.");
        Set<Long> control=new HashSet<>();
        for(P p:points) if(!control.add(key(p.x,p.z))) throw bad("Two waypoints share a column. Add a switchback to gain height.");
        ArrayList<P> out=new ArrayList<>(); Set<Long> used=new HashSet<>();
        V prev=V.of(points.getFirst());
        for(int i=1;i<points.size()-1;i++) {
            V a=V.of(points.get(i-1)),p=V.of(points.get(i)),b=V.of(points.get(i+1));
            if(!curve) { segment(out,used,prev,p); prev=p; continue; }
            V in=p.mix(a,Math.min(.33,1.8/p.dist(a))),fin=p.mix(b,Math.min(.33,1.8/p.dist(b)));
            segment(out,used,prev,in); prev=in;
            for(int j=1;j<=12;j++) {
                double t=j/12.0;
                V v=in.mix(p,t).mix(p.mix(fin,t),t);
                segment(out,used,prev,v); prev=v;
            }
        }
        segment(out,used,prev,V.of(points.getLast()));
        if(out.size()<2) throw bad("The route is too short.");
        out.set(0,points.getFirst()); out.set(out.size()-1,points.getLast());
        return List.copyOf(out);
    }
    public static List<Step> grade(List<P> route,int[] terrain,int tolerance,boolean stairMode) {
        final int n=route.size();
        if(n<2 || n>750 || terrain.length!=n || tolerance<0) throw bad("The trail profile is invalid.");
        final int a=route.getFirst().y, b=route.getLast().y;
        if(Math.abs((long)a-b)>=n) throw bad("The slope is too steep for this distance. Add a switchback or move the endpoints farther apart.");
        final long base=(long)a-n+1;
        final int range=2*n-1, states=3*range, inf=Integer.MAX_VALUE/4;
        int[] prev=new int[states], next=new int[states]; Arrays.fill(prev,inf);
        byte[][] from=new byte[n][states];
        long[] lo=new long[n], hi=new long[n];
        for(int i=0;i<n;i++) {
            P p=route.get(i);
            if(i>0) {
                P q=route.get(i-1);
                if(Math.abs((long)p.x-q.x)+Math.abs((long)p.z-q.z)!=1) throw bad("The route is not continuous.");
            }
            lo[i]=Math.max(Math.max((long)a-i,(long)b-(n-1-i)),(long)terrain[i]-tolerance);
            hi[i]=Math.min(Math.min((long)a+i,(long)b+(n-1-i)),(long)terrain[i]+tolerance);
            lo[i]=Math.max(lo[i],Integer.MIN_VALUE); hi[i]=Math.min(hi[i],Integer.MAX_VALUE);
            if(lo[i]>hi[i]) throw bad("The terrain is too far from the route at block "+(i+1)+". Add waypoints or switch to Grade.");
        }
        prev[(n-1)*3+1]=0;
        for(int i=1;i<n;i++) {
            Arrays.fill(next,inf);
            P p=route.get(i), q=route.get(i-1);
            boolean bendBefore=i>=2 && turn(route.get(i-2),q,p);
            boolean bendHere=i+1<n && turn(q,p,route.get(i+1));
            boolean found=false;
            for(long y=lo[i];y<=hi[i];y++) {
                int k=(int)(y-base);
                int local=(int)(3*Math.min(10000L,Math.abs(y-terrain[i]))+2*Math.min(10000L,Math.abs(y-p.y)));
                for(int d=-1;d<=1;d++) {
                    long yPrev=y-d;
                    if(yPrev<lo[i-1] || yPrev>hi[i-1]) continue;
                    int j=(int)(yPrev-base)*3, dest=k*3+d+1;
                    for(int pd=-1;pd<=1;pd++) {
                        if(stairMode && pd==1 && d==-1) continue;
                        int old=prev[j+pd+1]; if(old==inf) continue;
                        int penalty=(d==0?0:3)+(pd==d?0:2);
                        if(stairMode && ((bendBefore && d==-1) || (bendHere && d==1))) penalty+=18;
                        int score=old+local+penalty;
                        if(score<next[dest]) { next[dest]=score; from[i][dest]=(byte)pd; found=true; }
                    }
                }
            }
            if(!found) throw bad("Cannot connect the height profile near block "+(i+1)+". Move the waypoints farther apart or switch to Grade.");
            int[] tmp=next;next=prev;prev=tmp;
        }
        int[] ys=new int[n]; ys[n-1]=b;
        int off=(int)(b-base)*3, slope=0;
        for(int d=-1;d<=1;d++) if(prev[off+d+1]<prev[off+slope+1]) slope=d;
        for(int i=n-1;i>0;i--) {
            int k=(int)(ys[i]-base)*3+slope+1;
            ys[i-1]=ys[i]-slope;
            slope=from[i][k];
        }
        ArrayList<Step> result=new ArrayList<>(n);
        for(int i=0;i<n;i++) {
            P p=route.get(i), down=null;
            if(stairMode) {
                if(i>0 && ys[i-1]<ys[i]) down=route.get(i-1);
                if(i+1<n && ys[i+1]<ys[i]) down=route.get(i+1);
            }
            result.add(new Step(new P(p.x,ys[i],p.z),down==null?0:p.x-down.x,down==null?0:p.z-down.z));
        }
        return List.copyOf(result);
    }
    private static boolean turn(P a,P b,P c) { return b.x-a.x!=c.x-b.x || b.z-a.z!=c.z-b.z; }
}
