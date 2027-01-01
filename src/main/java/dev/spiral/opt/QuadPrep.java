package dev.spiral.opt;

import java.nio.*;
import java.util.concurrent.*;

/** A lane owns a contiguous interval of draw ranks, even for sorted translucency.
 * The producer retains the source until both lanes return. No renderer objects. */
final class QuadPrep {
    static final int BYTES=144, COMMAND=20;
    private static final ThreadPoolExecutor pool=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(2), Thread.ofPlatform().daemon().name("quad-pack-",0).factory());
    static { pool.allowCoreThreadTimeOut(true); }
    record Result(int visible,long workerNs,long callerNs,long joinNs) {}
    private record Lane(int visible,long ns) {}

    static Result prepare(ByteBuffer vertices,ByteBuffer order,int width,
                          ByteBuffer out,int base,int command) {
        int n=vertices.remaining()/BYTES;
        if (n<2 || vertices.remaining()%BYTES!=0 ||
            (order!=null && ((width!=2 && width!=4) || order.remaining()!=6*n*width))) return null;
        var v=vertices.slice().order(ByteOrder.nativeOrder());
        var indices=order==null ? null : order.slice().order(ByteOrder.nativeOrder());
        // For small cuts a queue handoff costs more than both contiguous copies.
        // Give the waking worker a shorter range to hide dispatch latency.
        int split=n>=2048 ? n/3 : n/2;
        CompletableFuture<Lane> first=null;
        try {
            if (n>=2048)
                first=CompletableFuture.supplyAsync(()->pack(v,indices,width,out,base,command,0,split),pool);
            Lane b=pack(v,indices,width,out,base,command+COMMAND,split,n);
            long before=System.nanoTime();
            Lane a=first==null ? pack(v,indices,width,out,base,command,0,split) : first.join();
            long join=first==null ? 0 : System.nanoTime()-before;
            if (a==null || b==null) return null;
            return new Result(a.visible+b.visible,first==null ? 0 : a.ns,
                              b.ns+(first==null ? a.ns : 0),join);
        } catch (RejectedExecutionException | CompletionException refused) {
            return null;
        } finally {
            if (first!=null && !first.isDone()) first.handle((r,e)->null).join();
        }
    }
    private static int index(ByteBuffer indices,int width,int rank) {
        return width==2 ? indices.getShort(rank*2)&65535 : indices.getInt(rank*4);
    }
    private static Lane pack(ByteBuffer v,ByteBuffer indices,int width,
                               ByteBuffer out,int base,int command,int start,int end) {
        long before=System.nanoTime();
        int count=0;
        if (indices==null) {
            count=end-start;
            out.put((base+start)*BYTES,v,start*BYTES,count*BYTES);
        } else for (int rank=start;rank<end;rank++) {
            // Bucket by the original sort rank. Never sort translucent faces by material.
            int i=rank*6,k=index(indices,width,i);
            if (k<0 || k%4!=0 || k>v.limit()/36-4 || index(indices,width,i+1)!=k+1 ||
                index(indices,width,i+2)!=k+2 || index(indices,width,i+3)!=k+2 ||
                index(indices,width,i+4)!=k+3 || index(indices,width,i+5)!=k) return null;
            int offset=k*36;
            out.put((base+start+count)*BYTES,v,offset,BYTES);
            count++;
        }
        out.putInt(command,6).putInt(command+4,count).putInt(command+8,0)
           .putInt(command+12,0).putInt(command+16,base+start);
        return new Lane(count,System.nanoTime()-before);
    }

}
