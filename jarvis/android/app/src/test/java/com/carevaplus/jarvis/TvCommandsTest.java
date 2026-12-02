package com.carevaplus.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TvCommandsTest {
    private static void check(String text, String action, String arg) {
        TvCommand c = TvCommands.parse(text);
        assertNotNull("no command for: " + text, c);
        assertEquals(text, action, c.action);
        assertEquals(text, arg, c.arg);
    }

    @Test public void english() {
        check("turn on the TV", TvCommand.Action.POWER_ON, null);
        check("switch off the telly", TvCommand.Action.POWER_OFF, null);
        check("volume up", TvCommand.Action.VOL_UP, "1");
        check("turn the volume up by 5", TvCommand.Action.VOL_UP, "5");
        check("volume down 30", TvCommand.Action.VOL_DOWN, "20");
        check("mute the TV", TvCommand.Action.MUTE, null);
        check("next channel", TvCommand.Action.CH_UP, "1");
        check("pause the TV", TvCommand.Action.PLAY_PAUSE, null);
        check("open YouTube on the TV", TvCommand.Action.OPEN_APP, "youtube");
        check("play Netflix on TV", TvCommand.Action.OPEN_APP, "netflix");
        check("go home on the TV", TvCommand.Action.HOME, null);
        check("press OK", TvCommand.Action.OK, null);
        check("Hey Jarvis, turn on the TV", TvCommand.Action.POWER_ON, null);
        check("turn the volume down", TvCommand.Action.VOL_DOWN, "1");
    }

    @Test public void tamil() {
        check("டிவி ஆன் பண்ணு", TvCommand.Action.POWER_ON, null);
        check("டிவியை ஆஃப் பண்ணு", TvCommand.Action.POWER_OFF, null);
        check("டிவியை ஆப் பண்ணு", TvCommand.Action.POWER_OFF, null);
        check("சத்தத்தை கூட்டு", TvCommand.Action.VOL_UP, "1");
        check("சவுண்ட் குறை", TvCommand.Action.VOL_DOWN, "1");
        check("டிவியில் யூடியூப் போடு", TvCommand.Action.OPEN_APP, "youtube");
        check("டிவியில் நெட்ஃபிளிக்ஸ் திற", TvCommand.Action.OPEN_APP, "netflix");
    }

    @Test public void tanglish() {
        check("tv on pannu", TvCommand.Action.POWER_ON, null);
        check("volume kammi pannu", TvCommand.Action.VOL_DOWN, "1");
    }

    @Test public void notTvCommands() {
        assertNull(TvCommands.parse("turn on the lights"));
        assertNull(TvCommands.parse("open YouTube"));
        assertNull(TvCommands.parse("what's on TV tonight?"));
        assertNull(TvCommands.parse("use the heavy model"));
        assertNull(TvCommands.parse(null));
    }

    @Test public void reviewFixes() {
        check("turn down the volume", TvCommand.Action.VOL_DOWN, "1");
        assertNull(TvCommands.parse("டிவியில் ஒரு பாட்டு போடு"));
        check("டிவி போடு", TvCommand.Action.POWER_ON, null);
        check("டிவியை போடு", TvCommand.Action.POWER_ON, null);
        check("டிவியில் யூடியூப் போடு", TvCommand.Action.OPEN_APP, "youtube");
        assertNull(TvCommands.parse("how do I mute my phone"));
        assertNull(TvCommands.parse("போனை ம்யூட் பண்ணு"));
        check("mute", TvCommand.Action.MUTE, null);
        check("mute the TV", TvCommand.Action.MUTE, null);
    }

    @Test public void channelsAndDpad() {
        check("previous channel", TvCommand.Action.CH_DOWN, "1");
        check("channel down 3", TvCommand.Action.CH_DOWN, "3");
        check("அடுத்த சேனல்", TvCommand.Action.CH_UP, "1");
        check("up", TvCommand.Action.UP, null);
        check("press left", TvCommand.Action.LEFT, null);
        check("press OK", TvCommand.Action.OK, null);
    }
}
