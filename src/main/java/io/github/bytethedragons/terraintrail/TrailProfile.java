package io.github.bytethedragons.terraintrail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import io.github.bytethedragons.terraintrail.Route.P;
import io.github.bytethedragons.terraintrail.Route.Step;

enum TrailProfile {
    MIXED("Slabs + stairs"), SLABS("Slabs only"), STAIRS("Stairs only");
    final String label;
    TrailProfile(String label){this.label=label;}
    TrailProfile next(){return values()[(ordinal()+1)%values().length];}
    boolean useStairs(){return this!=SLABS;}

    // Radius of the swept tread, measured from the centre of a voxel.
    // 3 and 5 stay exact on straight sections, with filled shoulders at bends.
    static boolean covers(int dx,int dz,int radius){
        return 4*(dx*dx+dz*dz)<=(2*radius+1)*(2*radius+1);
    }
    static int floor(int surface){return Math.floorDiv(surface-1,2);}
    static int height(int y,boolean half){return 2*y+(half?1:2);}
    static boolean half(int height){return Math.floorMod(height,2)==1;}
    static boolean joins(int a,int b,int delta){return Math.abs(a-b)<=delta;}

    List<Step> shape(List<Step> line,ToIntFunction<P> fit,Predicate<P> paving){
        if(this==STAIRS)return line;
        if(this==SLABS)return slabGrade(line,fit,paving);
        var out=new ArrayList<>(line);
        for(int i=1;i<line.size()-1;i++){
            Step s=line.get(i);P p=s.p();
            if(s.dx()==0&&s.dz()==0||paving.test(p))continue;
            int a=line.get(i-1).p().y(),b=line.get(i+1).p().y();
            // The high tile becomes a uniform half-height landing when a
            // single riser meets a level tread, even in a 90-degree turn.
            if(Math.min(a,b)==p.y()-1&&Math.max(a,b)==p.y())
                out.set(i,new Step(p,0,0,true));
        }
        return List.copyOf(out);
    }

    private static List<Step> slabGrade(List<Step> line,ToIntFunction<P> fit,Predicate<P> paving){
        final int reach=8,states=2*reach+1, inf=1_000_000;
        int n=line.size();
        var parent=new byte[n][states];
        var base=new int[n];
        int[] last=new int[states],now=new int[states];
        Arrays.fill(last,inf);
        for(int i=0;i<n;i++){
            P p=line.get(i).p();base[i]=height(p.y(),false)-reach;
            Arrays.fill(now,inf);
            boolean fixed=i==0||i==n-1||paving.test(p);
            for(int j=0;j<states;j++){
                if(fixed&&j!=reach)continue;
                int h=base[i]+j;
                P at=new P(p.x(),floor(h),p.z());
                int cost=fit.applyAsInt(at);
                if(cost<0||half(h)&&paving.test(at))continue;
                int local=4*Math.abs(j-reach)+Math.min(cost,80);
                if(i==0){now[j]=local;continue;}
                for(int d=-1;d<=1;d++){
                    int k=h+d-base[i-1];
                    if(k<0||k>=states||last[k]==inf)continue;
                    int alt=last[k]+local+(d==0?0:1);
                    if(alt<now[j]){now[j]=alt;parent[i][j]=(byte)k;}
                }
            }
            if(Arrays.stream(now).min().orElse(inf)==inf)
                throw new IllegalArgumentException("Slabs only: no continuous half-block grade near "+p.x()+", "+p.y()+", "+p.z()+". Add a longer switchback or use Slabs + stairs.");
            int[] tmp=last;last=now;now=tmp;
        }
        Step[] out=new Step[n];int j=reach;
        for(int i=n-1;i>=0;i--){
            P p=line.get(i).p();int h=base[i]+j;
            out[i]=new Step(new P(p.x(),floor(h),p.z()),0,0,half(h));
            j=parent[i][j];
        }
        return List.of(out);
    }
}
