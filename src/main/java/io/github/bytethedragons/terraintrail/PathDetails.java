package io.github.bytethedragons.terraintrail;

import java.util.*;
import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Wall;
import io.github.bytethedragons.terraintrail.TerrainTrail.*;

/** Optional details never excavate beyond the already approved road footprint. */
final class PathDetails {
    private PathDetails(){}
    private static final int[][] SIDES={{1,0},{-1,0},{0,1},{0,-1}};
    private static final BlockFace[] FACES={BlockFace.EAST,BlockFace.WEST,BlockFace.SOUTH,BlockFace.NORTH};
    private static final Set<Material> PLANT_SOIL=Set.of(Material.GRASS_BLOCK,Material.DIRT,Material.COARSE_DIRT,
            Material.ROOTED_DIRT,Material.PODZOL,Material.MOSS_BLOCK,Material.PALE_MOSS_BLOCK);
    static long key(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}
    private static Material paving(Theme theme){
        return switch(theme){
            case CALCRAMP -> Material.SMOOTH_SANDSTONE_SLAB;
            case LOOKOUT -> Material.POLISHED_ANDESITE_SLAB;
            case MILL -> Material.SPRUCE_SLAB;
            case BATH -> Material.SMOOTH_QUARTZ_SLAB;
            default -> null;
        };
    }
    static Map<Pos,BlockData> ramps(Soil s,Theme theme){
        Material material=paving(theme);
        if(material==null)return Map.of();
        LinkedHashMap<Pos,BlockData> out=new LinkedHashMap<>();
        var axis=s.steps();
        // Keep full height across level stretches; the slab bevel stays on
        // exposed edges. On slopes, use a bottom slab only when the high cell
        // meets a landing. Consecutive rises need stairs to remain walkable.
        for(Cell cell:s.floor().values()){
            if(!cell.paved()&&(!s.stairs() || cell.dx()==0&&cell.dz()==0)){
                Slab slab=(Slab)material.createBlockData();slab.setType(Slab.Type.TOP);
                out.put(cell.pos(),slab);
            }
        }
        if(!s.stairs())return out;
        for(int i=1;i<axis.size()-1;i++){
            var mid=axis.get(i);var now=mid.p();var left=axis.get(i-1);var right=axis.get(i+1);
            if(mid.dx()==0&&mid.dz()==0)continue;
            boolean climbsFromLeft=left.p().y()+1==now.y()&&right.p().y()==now.y();
            boolean climbsFromRight=right.p().y()+1==now.y()&&left.p().y()==now.y();
            if(!climbsFromLeft&&!climbsFromRight)continue;
            // Keep stairs at sharp bends and at changes of longitudinal grade.
            if(now.x()-left.p().x()!=right.p().x()-now.x()||now.z()-left.p().z()!=right.p().z()-now.z())continue;
            // Adjacent lower cell must be a full-height tread when approached;
            // adjacent landing offers the second half-block rise.
            for(int j=-2;j<=2;j++){
                int x=now.x()+j*mid.dz(),z=now.z()-j*mid.dx();
                Cell c=s.floor().get(key(x,z));
                if(c!=null&&!c.paved()&&c.pos().y()==now.y()&&c.dx()==mid.dx()&&c.dz()==mid.dz()){
                    Slab slab=(Slab)material.createBlockData();slab.setType(Slab.Type.BOTTOM);
                    out.put(c.pos(),slab);
                }
            }
        }
        return out;
    }
    private static Material border(Theme t,int x,int z,int index){
        int patch=Math.floorMod(x*11+z*13+index/3,23);
        int rhythm=Math.floorMod(index,13);
        return switch(t){
            case RAMPART -> Material.STONE_BRICK_WALL;
            case FIELDWALL -> patch<12?Material.MOSSY_COBBLESTONE_WALL:Material.COBBLESTONE_WALL;
            case CLOISTER -> rhythm<2?null:Material.DIORITE_WALL;
            case BASALTWALL -> patch<7?Material.BLACKSTONE_WALL:Material.POLISHED_BLACKSTONE_BRICK_WALL;
            case LOOKOUT -> rhythm<3?null:Material.TUFF_BRICK_WALL;
            case MILL -> rhythm==0||rhythm==1?null:Material.SPRUCE_FENCE;
            case FERNS -> rhythm<3?null:patch<4?Material.SPRUCE_LEAVES:patch<15?Material.FERN:null;
            case ORCHARD -> rhythm==1||rhythm==2?null:patch<5?Material.FLOWERING_AZALEA_LEAVES:patch<13?Material.OXEYE_DAISY:patch<17?Material.POPPY:null;
            case HEATHER -> rhythm<3?null:patch<8?Material.ALLIUM:patch<13?Material.AZURE_BLUET:patch<17?Material.OAK_LEAVES:null;
            case HEDGES -> rhythm<2?null:rhythm==11?Material.FERN:patch<5?Material.FLOWERING_AZALEA_LEAVES:Material.AZALEA_LEAVES;
            case BLUEWAY -> rhythm<3?null:patch<8?Material.CORNFLOWER:patch<13?Material.BLUE_ORCHID:patch<16?Material.OXEYE_DAISY:null;
            case ROMANCE -> rhythm>=4&&rhythm<=8?Material.BRICK_WALL:patch<7?Material.FLOWERING_AZALEA_LEAVES:patch<14?Material.POPPY:patch<18?Material.OXEYE_DAISY:null;
            default -> null;
        };
    }
    private static boolean decorated(Theme t){
        return switch(t){
            case RAMPART,FIELDWALL,CLOISTER,BASALTWALL,LOOKOUT,MILL,FERNS,ORCHARD,HEATHER,HEDGES,BLUEWAY,ROMANCE -> true;
            default -> false;
        };
    }
    private static boolean isWall(BlockData data){return data instanceof Wall;}
    private static boolean isFence(BlockData data){return data instanceof org.bukkit.block.data.type.Fence;}
    private static boolean plant(Material m){
        return switch(m){case FERN,OXEYE_DAISY,POPPY,ALLIUM,AZURE_BLUET,CORNFLOWER,BLUE_ORCHID -> true;default -> false;};
    }
    private static final Set<Material> LOW_GROWTH=Set.of(Material.WHEAT,Material.SHORT_GRASS,
            Material.FERN,Material.DEAD_BUSH,Material.SHORT_DRY_GRASS,Material.LEAF_LITTER,
            Material.MOSS_CARPET,Material.PALE_MOSS_CARPET,Material.SNOW);
    private record Spot(Pos point,boolean restoreSoil) {}
    private static Spot findSpot(World w,int x,int y,int z,Material decoration,TerrainTrail.Heat heat){
        for(int shift:new int[]{0,-1,1}){
            Pos p=new Pos(x,y+shift,z);
            if(p.y()<=w.getMinHeight()||p.y()+1>=w.getMaxHeight()||!w.isChunkLoaded(x>>4,z>>4))continue;
            if(!w.getWorldBorder().isInside(new Location(w,x+.5,p.y(),z+.5)))continue;
            Block block=p.block(w), up=block.getRelative(BlockFace.UP), ground=block.getRelative(BlockFace.DOWN);
            // Border landscaping may reuse wheat margins, but the other crops
            // are only cleared by the path itself, never for a decorative fringe.
            if(!(block.getType().isAir()||LOW_GROWTH.contains(block.getType()))||!up.getType().isAir())continue;
            Material base=ground.getType();
            boolean farmland=base==Material.FARMLAND;
            if(!farmland && (plant(decoration)?!PLANT_SOIL.contains(base):
                    !TerrainTrail.NAT.contains(base.name())||!base.isOccluding()))continue;
            boolean wet=false;
            for(int[] d:SIDES){
                int nx=x+d[0],nz=z+d[1];
                if(!w.isChunkLoaded(nx>>4,nz>>4)){wet=true;break;}
                Block neighbor=w.getBlockAt(nx,p.y(),nz);
                if(neighbor.isLiquid()||neighbor.getBlockData() instanceof Waterlogged water&&water.isWaterlogged()){
                    wet=true;break;
                }
            }
            if(!wet&&(!(plant(decoration)||decoration.isBurnable())||!heat.near(p)))return new Spot(p,farmland);
        }
        return null;
    }
    private static boolean uphillBank(World w,Pos edge,int dx,int dz){
        if(edge.y()+2>=w.getMaxHeight())return true;
        // A contiguous rise of at least two blocks immediately on this side
        // is the uphill bank. Do not treat flowers, wheat or an overhang as a bank.
        for(int k=1;k<=2;k++){
            int x=edge.x()+dx*k,z=edge.z()+dz*k;
            if(!w.isChunkLoaded(x>>4,z>>4))return true;
            if(w.getBlockAt(x,edge.y()+1,z).getType().isOccluding()&&
               w.getBlockAt(x,edge.y()+2,z).getType().isOccluding())return true;
        }
        return false;
    }
    static List<Entry> borders(Soil s,Theme theme,int width,int budget,TerrainTrail.Heat heat){
        if(!decorated(theme)||budget<=0)return List.of();
        World w=s.w();
        var axis=s.steps();var start=axis.getFirst().p();var end=axis.getLast().p();
        // Assign border candidates to nearest axis point, keeping the
        // decorations wholly outside the road and away from both entrances.
        Map<Long,Integer> centers=new HashMap<>();
        for(int i=0;i<axis.size();i++){var p=axis.get(i).p();centers.put(key(p.x(),p.z()),i);}
        LinkedHashMap<Pos,BlockData> detail=new LinkedHashMap<>();
        Set<Long> used=new HashSet<>();
        List<Entry> bases=new ArrayList<>();
        final int keep=width/2+2;
        for(Cell cell:s.floor().values()){
            if(cell.paved())continue;
            Pos pp=cell.pos();
            for(int[] d:SIDES){
                if(detail.size()+bases.size()>=budget)break;
                int x=pp.x()+d[0],z=pp.z()+d[1];
                long k=key(x,z);
                if(s.floor().containsKey(k)||used.contains(k)||Math.abs(x-start.x())+Math.abs(z-start.z())<=keep||
                        Math.abs(x-end.x())+Math.abs(z-end.z())<=keep)continue;
                int nearest=-1,score=Integer.MAX_VALUE;
                for(int u=-4;u<=4;u++)for(int v=-4;v<=4;v++){
                    Integer j=centers.get(key(x+u,z+v));if(j==null)continue;
                    int distance=u*u+v*v+Math.abs(axis.get(j).p().y()-pp.y())*2;
                    if(distance<score||distance==score&&j<nearest){nearest=j;score=distance;}
                }
                if(nearest<0)continue;
                Material type=border(theme,x,z,nearest);
                if(type==null||uphillBank(w,pp,d[0],d[1]))continue;
                Spot spot=findSpot(w,x,pp.y()+1,z,type,heat);
                if(spot==null || detail.size()+bases.size()+(spot.restoreSoil()?2:1)>budget)continue;
                Pos p=spot.point();
                if(spot.restoreSoil()){
                    Pos support=new Pos(x,p.y()-1,z);
                    // Only the cell underneath the ornament is converted. Crop + original
                    // moisture level are both included in the ordinary undo transaction.
                    var replacement=(plant(type)||type.name().endsWith("_LEAVES"))?Material.DIRT:Material.PACKED_MUD;
                    bases.add(new Entry(support,support.block(w).getBlockData(),replacement.createBlockData()));
                }
                BlockData data=type.createBlockData();
                if(data instanceof Leaves l)l.setPersistent(true);
                detail.put(p,data);used.add(k);
            }
        }
        ArrayList<Entry> entries=new ArrayList<>(detail.size()+bases.size());
        entries.addAll(bases);
        for(var e:detail.entrySet()){
            Pos p=e.getKey();BlockData data=e.getValue();
            if(isWall(data)||isFence(data)){
                for(int i=0;i<SIDES.length;i++){
                    int[] d=SIDES[i];
                    BlockData neighbor=detail.get(new Pos(p.x()+d[0],p.y(),p.z()+d[1]));
                    if(data instanceof Wall wall)wall.setHeight(FACES[i],isWall(neighbor)?Wall.Height.LOW:Wall.Height.NONE);
                    else if(data instanceof MultipleFacing fence)fence.setFace(FACES[i],isFence(neighbor));
                }
            }
            entries.add(new Entry(p,p.block(w).getBlockData(),data));
        }
        return entries;
    }
}
