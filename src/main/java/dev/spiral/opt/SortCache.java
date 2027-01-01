package dev.spiral.opt;

import java.util.Arrays;

/** Reuse only a currently valid stable permutation. Otherwise subtract the
 * minimum and sort the varying range in at most three stable counting passes.
 * Render-thread scratch is consumed synchronously by SortState's index writer. */
final class SortCache {
    private final int[][] ranks=new int[8][];
    private final int[] counts=new int[1024];
    private int[] scratch=new int[0];
    private final int[][] inputs=new int[ranks.length][];
    private int next;
    int[] keys(int n) {
        for (int[] input:inputs) if (input!=null && input.length==n) return input;
        return inputs[next]=new int[n];
    }
    long reused,passes;

    int[] order(int[] keys) {
        int n=keys.length,slot=-1;
        for (int i=0;i<ranks.length;i++)
            if (ranks[i]!=null && ranks[i].length==n) { slot=i; break; }
        if (slot>=0 && ordered(ranks[slot],keys)) {
            reused++;
            return ranks[slot];
        }
        int min=keys[0],max=min;
        for (int k:keys) {
            min=Math.min(min,k);
            max=Math.max(max,k);
        }
        if ((long)max-min >= (1L<<30)) return null;
        if (slot<0) {
            slot=next;
            next=(next+1)%ranks.length;
            ranks[slot]=new int[n];
        }
        int bits=32-Integer.numberOfLeadingZeros(max-min);
        int steps=bits<=10 ? 1 : bits<=20 ? 2 : 3;
        int width=(bits+steps-1)/steps, mask=(1<<width)-1;
        if (scratch.length<n) scratch=new int[n];
        int[] dest=(steps&1)==1 ? ranks[slot] : scratch;
        int[] source=null;
        for (int pass=0;pass<steps;pass++) {
            int shift=pass*width;
            Arrays.fill(counts,0,mask+1,0);
            for (int k:keys) counts[((k-min)>>>shift)&mask]++;
            int total=0;
            for (int i=0;i<=mask;i++) {
                int size=counts[i];
                counts[i]=total;
                total+=size;
            }
            for (int i=0;i<n;i++) {
                int id=source==null ? i : source[i];
                dest[counts[((keys[id]-min)>>>shift)&mask]++]=id;
            }
            source=dest;
            dest=dest==scratch ? ranks[slot] : scratch;
        }
        passes+=steps;
        return ranks[slot];
    }
    private static boolean ordered(int[] rank,int[] keys) {
        for (int i=1;i<rank.length;i++) {
            int a=rank[i-1],b=rank[i];
            if (keys[a]>keys[b] || (keys[a]==keys[b] && a>b)) return false;
        }
        return true;
    }
    void clear() {
        Arrays.fill(ranks,null);
        Arrays.fill(inputs,null);
        scratch=new int[0];
    }
}
