package dev.spiral.probe;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayGateTest {
    @Test public void onlyAnUnobstructedRunningWorldCanStartRecording() {
        for (int state=0; state<32; state++) {
            assertEquals("state "+state, state==3, PlayGate.playable((state&1)!=0, (state&2)!=0,
                (state&4)!=0, (state&8)!=0, (state&16)!=0));
        }
    }
}
