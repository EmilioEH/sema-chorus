package com.emilioeh.semachorus

import com.emilioeh.semachorus.work.Action
import com.emilioeh.semachorus.work.ActionParser
import org.junit.Assert.*
import org.junit.Test

class ActionParserTest {
    @Test fun parsesAllSupportedTagsAndUnfencesCodeBlocks() {
        val reply = """
            Checking first.
            <list/>
            <list path="src"/>
            <search query="tip" path="src"/>
            <read path="index.html" start="5" end="25"/>
            <write path="app.js">
            ```js
            console.log("hi");
            ```
            </write>
            <edit path="index.html">
            <find>
            <h1>Old</h1>
            </find>
            <replace>
            <h1>New</h1>
            </replace>
            </edit>
            <delete path="unused.js"/>
            <done/>
        """.trimIndent()

        val parsed = ActionParser.parse(reply)
        assertTrue(parsed.done)
        assertTrue(parsed.problems.isEmpty())
        assertEquals(7, parsed.actions.size)
        assertEquals(Action.ListFiles(""), parsed.actions[0])
        assertEquals(Action.ListFiles("src"), parsed.actions[1])
        assertEquals(Action.Search("tip", "src"), parsed.actions[2])
        assertEquals(Action.Read("index.html", 5, 25), parsed.actions[3])
        assertEquals(Action.Write("app.js", "console.log(\"hi\");\n"), parsed.actions[4])
        assertEquals(Action.Edit("index.html", "<h1>Old</h1>", "<h1>New</h1>"), parsed.actions[5])
        assertEquals(Action.Delete("unused.js"), parsed.actions[6])
    }

    @Test fun reportsUnclosedWriteOrEditTag() {
        val parsed = ActionParser.parse("""<write path="broken.js">const x = 1;""")
        assertTrue(parsed.actions.isEmpty())
        assertFalse(parsed.done)
        assertEquals(1, parsed.problems.size)
        assertTrue(parsed.problems[0].contains("not closed"))
    }
}
