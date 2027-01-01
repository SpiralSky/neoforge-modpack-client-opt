package dev.spiral.opt;

import java.nio.*;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL44C.*;

/** Render-thread only. Append into a page until full, fence it once, skip busy pages. */
final class InstancePages {
    static final int LIMIT=24576, DATA=LIMIT*QuadPrep.BYTES, SLOT=2*QuadPrep.COMMAND;
    private static final int SLOTS=128;
    private static final Page[] pages=new Page[3];
    // Append-only ranges for repeated exact streams. Never part of the recycling ring.
    private static final Page[] retained=new Page[4];
    static final class Saved {
        Page page;
        int command,visible;
    }
    private static Page current;
    private static Object context;
    static long prepared,empty,fenceBusy;
    static int mappedBytes() {
        return 0; // CPU staging only
    }
    static long reused,busy,refused,workerNs,callerNs,joinNs,waitNs,submitNs,culled,draws,instances;
    static final class Page {
        int buffer,vao,element,next,slot;
        long fence;
        ByteBuffer data;
        Page() {
            int old=glGetInteger(GL_VERTEX_ARRAY_BINDING),array=glGetInteger(GL_ARRAY_BUFFER_BINDING);
            try {
                buffer=glGenBuffers();
                glBindBuffer(GL_ARRAY_BUFFER,buffer);
                int capacity=DATA+SLOTS*SLOT;
                glBufferData(GL_ARRAY_BUFFER,capacity,GL_DYNAMIC_DRAW);
                data=ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder());
                vao=glGenVertexArrays();
                glBindVertexArray(vao);
                for (int i=0;i<9;i++) {
                    glEnableVertexAttribArray(6+i);
                    glVertexAttribIPointer(6+i,4,GL_UNSIGNED_INT,QuadPrep.BYTES,16L*i);
                    glVertexAttribDivisor(6+i,1);
                }
                element=glGenBuffers();
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,element);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER,new short[]{0,1,2,2,3,0},GL_STATIC_DRAW);
            } finally {
                glBindVertexArray(old);
                glBindBuffer(GL_ARRAY_BUFFER,array);
            }
        }
        boolean ready() {
            if (data==null || fence<0) return false;
            if (fence!=0) {
                int status=glClientWaitSync(fence,0,0);
                if (status!=GL_ALREADY_SIGNALED && status!=GL_CONDITION_SATISFIED) { fenceBusy++; return false; }
                glDeleteSync(fence);
                fence=0;
                next=slot=0;
            }
            return true;
        }
        void close() {
            if (fence>0) glDeleteSync(fence);
            glDeleteVertexArrays(vao);
            glDeleteBuffers(element);
            glDeleteBuffers(buffer);
        }
    }
    static void clear() {
        current=null;
        release(retained);
        release(pages);
    }
    private static void release(Page[] pages) {
        for (int i=0;i<pages.length;i++) {
            if (pages[i]!=null && GL.getCapabilities()==context) pages[i].close();
            pages[i]=null;
        }
    }
    private static Page acquire(int count,boolean keep) {
        if (context!=GL.getCapabilities()) {
            clear();
            context=GL.getCapabilities();
        }
        if (keep) {
            for (int i=0;i<retained.length;i++) {
                if (retained[i]==null) retained[i]=new Page();
                Page p=retained[i];
                if (p.data!=null && p.next+count<=LIMIT && p.slot<SLOTS) return p;
            }
        }
        if (current!=null) {
            if (current.next+count<=LIMIT && current.slot<SLOTS) return current;
            current.fence=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
            if (current.fence==0) current.fence=-1;
            current=null;
        }
        for (int i=0;i<pages.length;i++) {
            if (pages[i]==null) pages[i]=new Page();
            if (pages[i].ready()) return current=pages[i];
        }
        return null;
    }
    static boolean draw(ByteBuffer vertices,ByteBuffer order,int width,int flag,Saved saved) {
        int n=vertices.remaining()/QuadPrep.BYTES;
        if (n>LIMIT) { refused++; return false; }
        if (saved!=null && saved.page!=null && context==GL.getCapabilities()) {
            reused++;
            culled+=n-saved.visible;
            return submit(saved.page,saved.command,saved.visible,flag);
        }
        boolean keep=saved!=null && saved.page==null;
        Page page=acquire(n,keep);
        if (page==null) { busy++; return false; }
        int command=DATA+page.slot*SLOT;
        long before=System.nanoTime();
        prepared++;
        var result=QuadPrep.prepare(vertices,order,width,page.data,page.next,command);
        waitNs+=System.nanoTime()-before;
        if (result==null) { refused++; return false; }
        workerNs+=result.workerNs();
        callerNs+=result.callerNs();
        joinNs+=result.joinNs();
        culled+=n-result.visible();
        if (result.visible()==0) { empty++; return true; }
        int offset=page.next*QuadPrep.BYTES;
        int previous=glGetInteger(GL_COPY_WRITE_BUFFER_BINDING);
        try {
            glBindBuffer(GL_COPY_WRITE_BUFFER,page.buffer);
            glBufferSubData(GL_COPY_WRITE_BUFFER,offset,page.data.slice(offset,n*QuadPrep.BYTES));
            glBufferSubData(GL_COPY_WRITE_BUFFER,command,page.data.slice(command,SLOT));
        } finally { glBindBuffer(GL_COPY_WRITE_BUFFER,previous); }
        page.next+=n;
        page.slot++;
        if (keep && page!=current) {
            saved.page=page;
            saved.command=command;
            saved.visible=result.visible();
        }
        return submit(page,command,result.visible(),flag);
    }
    private static boolean submit(Page page,int command,int visible,int flag) {
        long before=System.nanoTime();
        int vao=glGetInteger(GL_VERTEX_ARRAY_BINDING),indirect=glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);
        try {
            glBindVertexArray(page.vao);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER,page.buffer);
            glUniform1i(flag,1);
            glMultiDrawElementsIndirect(GL_TRIANGLES,GL_UNSIGNED_SHORT,(long)command,2,0);
            draws++;
            instances+=visible;
        } finally {
            glUniform1i(flag,0);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER,indirect);
            glBindVertexArray(vao);
            submitNs+=System.nanoTime()-before;
        }
        return true;
    }
}
