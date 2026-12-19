package io.github.bytethedragons.terraintrail;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import io.github.bytethedragons.terraintrail.TerrainTrail.Entry;
import io.github.bytethedragons.terraintrail.TerrainTrail.Plan;
import io.github.bytethedragons.terraintrail.TerrainTrail.Pos;

/** Bounded, per-builder and per-world undo/redo history. Only public block states, never tile NBT. */
final class TrailHistory {
    private static final int MAGIC=0x54544831, MAX_DEPTH=5, MAX_CHANGES=50000;
    record Key(UUID owner,UUID world) {}
    record Stack(ArrayDeque<Plan> undo,ArrayDeque<Plan> redo) {
        Stack(){this(new ArrayDeque<>(),new ArrayDeque<>());}
        void built(Plan plan){push(undo,plan);redo.clear();}
        void moved(boolean backwards){push(backwards?redo:undo,(backwards?undo:redo).removeFirst());}
        private static void push(ArrayDeque<Plan> queue,Plan p){
            queue.addFirst(p);while(queue.size()>MAX_DEPTH)queue.removeLast();
        }
    }
    private final Path folder;
    TrailHistory(Path data){folder=data.resolve("trail-history");}
    private Path file(Key key){return folder.resolve(key.owner()+"-"+key.world()+".bin.gz");}
    Stack load(Key key,World w)throws IOException{
        Path path=file(key);if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return new Stack();
        if(Files.size(path)>8_000_000)throw new IOException("TerrainTrail history file too large.");
        try(var in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(path))))){
            if(in.readInt()!=MAGIC)throw new IOException("Unknown TerrainTrail history format.");
            return new Stack(readQueue(in,w),readQueue(in,w));
        }
    }
    private static ArrayDeque<Plan> readQueue(DataInputStream in,World w)throws IOException{
        var q=new ArrayDeque<Plan>();int size=in.readUnsignedByte();
        if(size>MAX_DEPTH)throw new IOException("Unexpected trail history depth.");
        for(int i=0;i<size;i++){
            String title=in.readUTF();int count=in.readInt(),pal=in.readInt();
            if(count<1||count>MAX_CHANGES||pal<1||pal>2*count)throw new IOException("Invalid trail history counts.");
            var palette=new BlockData[pal];
            for(int j=0;j<pal;j++)palette[j]=Bukkit.createBlockData(in.readUTF());
            var entries=new ArrayList<Entry>(count);var coordinates=new HashSet<Pos>();
            for(int j=0;j<count;j++){
                int x=in.readInt(),y=in.readInt(),z=in.readInt(),a=in.readInt(),b=in.readInt();
                Pos at=new Pos(x,y,z);
                if(Math.abs((long)x)>30_000_000||Math.abs((long)z)>30_000_000||y<w.getMinHeight()||y>=w.getMaxHeight()||
                        a<0||a>=pal||b<0||b>=pal||!coordinates.add(at))throw new IOException("Invalid trail restoration entry.");
                entries.add(new Entry(at,palette[a],palette[b]));
            }
            q.addLast(new Plan(w,List.copyOf(entries),List.of(),0,0,0,0,title));
        }
        return q;
    }
    void save(Key key,Stack stack)throws IOException{
        Files.createDirectories(folder);Path path=file(key);
        Path temporary=Files.createTempFile(folder,"trail-",".tmp");
        try{
            try(var out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temporary))))){
                out.writeInt(MAGIC);writeQueue(out,stack.undo());writeQueue(out,stack.redo());
            }
            try{Files.move(temporary,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temporary,path,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(temporary);}
    }
    private static void writeQueue(DataOutputStream out,ArrayDeque<Plan> q)throws IOException{
        out.writeByte(q.size());
        for(Plan plan:q){
            var palette=new LinkedHashMap<BlockData,Integer>();
            for(Entry e:plan.changes()){
                palette.computeIfAbsent(e.old(),ignored->palette.size());
                palette.computeIfAbsent(e.next(),ignored->palette.size());
            }
            out.writeUTF(plan.title());out.writeInt(plan.changes().size());out.writeInt(palette.size());
            for(BlockData b:palette.keySet())out.writeUTF(b.getAsString());
            for(Entry e:plan.changes()){
                out.writeInt(e.pos().x());out.writeInt(e.pos().y());out.writeInt(e.pos().z());
                out.writeInt(palette.get(e.old()));out.writeInt(palette.get(e.next()));
            }
        }
    }
}
