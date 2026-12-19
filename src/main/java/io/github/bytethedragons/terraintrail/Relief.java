package io.github.bytethedragons.terraintrail;

import java.util.*;
import java.util.function.Supplier;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.*;
import static io.github.bytethedragons.terraintrail.AutoTrail.*;

/** Takes a bounded snapshot of already loaded chunks on the main thread.
 * Only immutable data is queried by the route worker. */
final class Relief {
    private static final Set<String> STONE=Set.of("SMOOTH_BASALT","BASALT","DRIPSTONE_BLOCK","BLACKSTONE");
    private static final Set<String> SMALL=Set.of("GLOW_LICHEN","VINE","HANGING_ROOTS","BUSH","FIREFLY_BUSH","WILDFLOWERS","DANDELION","POPPY","BLUE_ORCHID","AZURE_BLUET","CORNFLOWER","OXEYE_DAISY","LILY_OF_THE_VALLEY","ALLIUM","BROWN_MUSHROOM","RED_MUSHROOM");
    private static final Set<String> PAVING_FULL=Set.of("BRICKS","TERRACOTTA","QUARTZ_BLOCK","SMOOTH_QUARTZ","QUARTZ_BRICKS",
            "SMOOTH_STONE","CUT_SANDSTONE","CUT_RED_SANDSTONE","SMOOTH_SANDSTONE","SMOOTH_RED_SANDSTONE","PURPUR_BLOCK",
            "POLISHED_GRANITE","POLISHED_DIORITE","POLISHED_ANDESITE","POLISHED_DEEPSLATE","POLISHED_TUFF","POLISHED_BASALT",
            "POLISHED_BLACKSTONE","CHISELED_STONE_BRICKS","CHISELED_TUFF","CHISELED_TUFF_BRICKS","DEEPSLATE_TILES","CRACKED_DEEPSLATE_TILES");
    private static boolean paving(Material m,String name){
        return m.isOccluding()&&(PAVING_FULL.contains(name)||name.endsWith("_BRICKS")||
                name.endsWith("_PLANKS")||name.endsWith("_TERRACOTTA"));
    }
    private static int type(Material m,Supplier<BlockData> data){
        if(m.isAir())return AIR;
        if(m==Material.WATER)return WATER;
        if(m==Material.LAVA)return LAVA;
        if(m==Material.BUBBLE_COLUMN)return WET;
        String name=m.name();
        if(TerrainTrail.NAT.contains(name)||STONE.contains(name))
            return m==Material.SAND||m==Material.RED_SAND||m==Material.GRAVEL?LOOSE:ROCK;
        var state=data.get();
        if(state instanceof Waterlogged water&&water.isWaterlogged())return WET;
        if(paving(m,name))return PAVED;
        if(TerrainTrail.clearable(m)||SMALL.contains(name)){
            if(state instanceof Bisected b)return b.getHalf()==Bisected.Half.TOP?UPPER:LOWER;
            return HERB;
        }
        return LOCKED;
    }
    static AutoTrail live(World w,int width,int supports,boolean stairs,boolean curve){
        return new AutoTrail((x,y,z)->{
            if(!w.isChunkLoaded(x>>4,z>>4))return OUT;
            Block block=w.getBlockAt(x,y,z);
            return type(block.getType(),block::getBlockData);
        },w.getMinHeight(),w.getMaxHeight(),width,supports,stairs,curve);
    }
    static Set<Long> requested(List<Route.P> points){
        Set<Long> wanted=new LinkedHashSet<>();
        long length=0;
        for(int i=1;i<points.size();i++){
            var a=points.get(i-1);var b=points.get(i);
            int steps=Math.max(1,dst(a,b));
            if((length+=steps)>850)throw limit();
            int margin=Math.min(32,19+Math.max(0,Math.abs(b.y()-a.y())-steps)/2);
            int samples=(steps+3)/4;
            for(int j=0;j<=samples;j++){
                double t=(double)j/samples;
                int x=(int)Math.round(a.x()+(b.x()-a.x())*t),z=(int)Math.round(a.z()+(b.z()-a.z())*t);
                for(int cx=(x-margin)>>4;cx<=(x+margin)>>4;cx++)for(int cz=(z-margin)>>4;cz<=(z+margin)>>4;cz++)
                    wanted.add(key(cx,cz));
            }
        }
        if(wanted.size()>220)throw limit();
        return wanted;
    }
    static AutoTrail capture(World w,List<Route.P> points,int width,int supports,boolean stairs,boolean curve){
        Map<Long,ChunkSnapshot> snapshots=new HashMap<>();
        for(long k:requested(points)){
            int x=(int)(k>>32),z=(int)k;
            if(w.isChunkLoaded(x,z))snapshots.put(k,w.getChunkAt(x,z).getChunkSnapshot(false,false,false,false));
        }
        return captured(w,snapshots,width,supports,stairs,curve);
    }
    static AutoTrail captured(World w,Map<Long,ChunkSnapshot> snapshots,int width,int supports,boolean stairs,boolean curve){
        var border=w.getWorldBorder();Location center=border.getCenter();
        double edge=border.getSize()/2,bx=center.getX(),bz=center.getZ();
        return new AutoTrail((x,y,z)->{
            if(Math.abs(x+.5-bx)>=edge||Math.abs(z+.5-bz)>=edge)return LOCKED;
            var chunk=snapshots.get(key(x>>4,z>>4));
            if(chunk==null)return OUT;
            return type(chunk.getBlockType(x&15,y,z&15),()->chunk.getBlockData(x&15,y,z&15));
        },w.getMinHeight(),w.getMaxHeight(),width,supports,stairs,curve);
    }
}
