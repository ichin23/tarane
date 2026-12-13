package org.ytm.app.update

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun notes_become_headings_bullets_and_bold_runs() {
        val notes = """
            # Tarane 1.0.3

            A smaller one.

            **Playback**
            - The **widget** follows the queue.
            • Lyrics load faster.
            ## Fixes
            * Sign-in no longer hangs.
            ---
            **Full Changelog**: https://github.com/manish0467/tarane/compare/v1.0.2...v1.0.3
        """.trimIndent()
        assertEquals(
            listOf(
                NoteBlock.Paragraph(listOf(NoteRun("A smaller one."))),
                NoteBlock.Heading("Playback"),
                NoteBlock.Bullet(listOf(NoteRun("The "), NoteRun("widget", bold = true), NoteRun(" follows the queue."))),
                NoteBlock.Bullet(listOf(NoteRun("Lyrics load faster."))),
                NoteBlock.Heading("Fixes"),
                NoteBlock.Bullet(listOf(NoteRun("Sign-in no longer hangs."))),
            ),
            parseNotes(notes),
        )
    }

    @Test
    fun an_unclosed_bold_marker_stays_as_written() {
        assertEquals(listOf(NoteRun("2 **3")), runs("2 **3"))
        assertEquals(listOf(NoteRun("use `foo")), runs("use `foo"))
        assertEquals(emptyList<NoteBlock>(), parseNotes("  \n"))
    }

    @Test
    fun inline_code_and_https_images_are_parsed() {
        val notes = """
            ![Release banner](https://example.com/banner.png)
            # Hotfix
            Use `tarane-1.0.8.apk` on **arm64-v8a** or `universal`.
            ![Ignored](http://insecure.example.com/img.png)
        """.trimIndent()
        assertEquals(
            listOf(
                NoteBlock.Image("Release banner", "https://example.com/banner.png"),
                NoteBlock.Heading("Hotfix"),
                NoteBlock.Paragraph(
                    listOf(
                        NoteRun("Use "),
                        NoteRun("tarane-1.0.8.apk", code = true),
                        NoteRun(" on "),
                        NoteRun("arm64-v8a", bold = true),
                        NoteRun(" or "),
                        NoteRun("universal", code = true),
                        NoteRun("."),
                    ),
                ),
                NoteBlock.Paragraph(listOf(NoteRun("![Ignored](http://insecure.example.com/img.png)"))),
            ),
            parseNotes(notes),
        )
    }
}
