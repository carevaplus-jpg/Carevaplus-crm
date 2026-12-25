package com.jithish.jarvis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 0.9.0: the hologram workbench. */
class NineTest {
    @Test fun modelsHavePartsAndFitTheTable() {
        for (m in Workshop.all) {
            assertTrue(m.parts.size >= 3, m.name)
            assertTrue(m.edgeCount in 40..2000, "${m.name} has ${m.edgeCount} edges")
            for (part in m.parts) for (e in part.edges) for (q in listOf(e.a, e.b)) {
                assertTrue(kotlin.math.abs(q.x) <= 1.4f && kotlin.math.abs(q.y) <= 1.4f && kotlin.math.abs(q.z) <= 1.4f, "${m.name} ${part.label} out of bounds")
            }
        }
        assertEquals(11, Workshop.drone.parts.size)
    }

    @Test fun explodingMovesPartsOut() {
        val rotor = Workshop.drone.parts.first { it.label == "ROTOR 1" }
        val before = Workshop.centre(rotor, 0f)
        val after = Workshop.centre(rotor, 1f)
        assertTrue(after.y > before.y + 0.5f)
        val e = rotor.edges.first()
        assertEquals(e, Workshop.placed(rotor, e, 0f))
    }

    @Test fun voiceCommands() {
        assertEquals(WorkshopCommand.Open, WorkshopCommand.parse("Jarvis, open the workshop", inWorkshop = false))
        assertTrue(WorkshopCommand.parse("show the jet engine in the workbench", inWorkshop = false) == WorkshopCommand.Show(Workshop.engine))
        assertNull(WorkshopCommand.parse("explode", inWorkshop = false))
        assertNull(WorkshopCommand.parse("what's the weather", inWorkshop = false))
        assertEquals(WorkshopCommand.Explode, WorkshopCommand.parse("Jarvis, take it apart", inWorkshop = true))
        assertEquals(WorkshopCommand.Explode, WorkshopCommand.parse("explode", inWorkshop = true))
        assertEquals(WorkshopCommand.Assemble, WorkshopCommand.parse("put it back together", inWorkshop = true))
        assertEquals(WorkshopCommand.Show(Workshop.arm), WorkshopCommand.parse("show me the robot arm", inWorkshop = true))
        assertEquals(WorkshopCommand.Next, WorkshopCommand.parse("next one", inWorkshop = true))
        assertEquals(WorkshopCommand.Turn(-45f), WorkshopCommand.parse("rotate left", inWorkshop = true))
        assertEquals(WorkshopCommand.Spin(true), WorkshopCommand.parse("spin it", inWorkshop = true))
        assertEquals(WorkshopCommand.Spin(false), WorkshopCommand.parse("stop spinning", inWorkshop = true))
        assertIs<WorkshopCommand.Zoom>(WorkshopCommand.parse("zoom in", inWorkshop = true))
        assertEquals(WorkshopCommand.Close, WorkshopCommand.parse("close the workbench", inWorkshop = true))
        assertNull(WorkshopCommand.parse("what time is it", inWorkshop = true))
        assertEquals("Taking the quad drone apart: 11 parts.", WorkshopCommand.reply(WorkshopCommand.Explode, Workshop.drone, "sir"))
    }
}
