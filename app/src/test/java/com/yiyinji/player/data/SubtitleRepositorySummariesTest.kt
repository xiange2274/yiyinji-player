package com.yiyinji.player.data

import com.yiyinji.player.model.SubtitleLine
import com.yiyinji.player.model.SubtitleRecord
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class SubtitleRepositorySummariesTest {

    @Test
    fun listAllSummaries_skipsBadOrEmptyAndSortsDescending() {
        val dir = createTempDirectory("sub_repo_test").toFile()
        try {
            val repo = SubtitleRepository(dir)
            val older = SubtitleRecord(
                canonicalKey = "1:old",
                albumId = "alb_1",
                albumTitle = "W1",
                trackTitle = "T1",
                lines = listOf(SubtitleLine(0, 0.0, 1.0, "a", "a", "一")),
                updatedAt = 100L,
            )
            val newer = SubtitleRecord(
                canonicalKey = "2:new",
                albumId = "alb_2",
                albumTitle = "W2",
                trackTitle = "T2",
                lines = listOf(SubtitleLine(0, 0.0, 1.0, "b", "b", "二")),
                updatedAt = 300L,
            )
            val emptyLines = SubtitleRecord(
                canonicalKey = "3:empty",
                albumId = "alb_3",
                lines = emptyList(),
                updatedAt = 500L,
            )
            val blankKey = SubtitleRecord(
                canonicalKey = "",
                albumId = "alb_4",
                lines = listOf(SubtitleLine(0, 0.0, 1.0, "c", "c", "三")),
                updatedAt = 600L,
            )

            repo.save(older)
            repo.save(newer)
            repo.save(emptyLines)
            repo.save(blankKey)
            File(dir, "subtitles/corrupted.json").writeText("{not valid json", Charsets.UTF_8)

            val list = repo.listAllSummaries()
            assertEquals(listOf("2:new", "1:old"), list.map { it.canonicalKey })
        } finally {
            dir.deleteRecursively()
        }
    }
}
