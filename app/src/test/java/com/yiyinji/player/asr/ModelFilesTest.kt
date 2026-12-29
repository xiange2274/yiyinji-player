package com.yiyinji.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeSized(name: String, bytes: Int) = tmp.newFile(name).apply { writeBytes(ByteArray(bytes)) }

    @Test
    fun ctc_model_ignores_vad_and_prefers_model_int8() {
        val dir = tmp.root
        writeSized("silero_vad.onnx", 2_000_000)
        assertFalse(ModelFiles.isReady(dir, AsrEngineKind.NEMO_CTC))
        writeSized("tokens.txt", 20_000)
        val m = writeSized("model.int8.onnx", 2_000_000)
        assertTrue(ModelFiles.isReady(dir, AsrEngineKind.NEMO_CTC))
        assertEquals(m.name, ModelFiles.findCtcModel(dir)?.name)
        // Also should not be considered ready as Whisper (no encoder/decoder)
        assertFalse(ModelFiles.isReady(dir, AsrEngineKind.WHISPER))
    }

    @Test
    fun whisper_model_files_resolve_tokens_and_encoder_decoder() {
        val dir = tmp.root
        writeSized("turbo-tokens.txt", 50_000)
        assertFalse(ModelFiles.isReady(dir, AsrEngineKind.WHISPER))
        writeSized("turbo-encoder.int8.onnx", 2_000_000)
        writeSized("turbo-decoder.int8.onnx", 1_000_000)
        assertTrue(ModelFiles.isReady(dir, AsrEngineKind.WHISPER))
        assertEquals("turbo-tokens.txt", ModelFiles.findTokens(dir)?.name)
        assertEquals("turbo-encoder.int8.onnx", ModelFiles.findEncoder(dir)?.name)
    }

    @Test
    fun delete_model_files_clears_only_target_profile_directory() {
        val targetDir = tmp.newFolder("kotoba")
        val siblingDir = tmp.newFolder("parakeet")
        java.io.File(targetDir, "encoder.int8.onnx").writeBytes(ByteArray(2 * 1024 * 1024))
        java.io.File(targetDir, "decoder.int8.onnx").writeBytes(ByteArray(1 * 1024 * 1024))
        java.io.File(targetDir, "tokens.txt").writeBytes(ByteArray(10_000))
        java.io.File(siblingDir, "model.int8.onnx").writeBytes(ByteArray(2 * 1024 * 1024))
        java.io.File(siblingDir, "tokens.txt").writeBytes(ByteArray(10_000))

        assertTrue(ModelFiles.isReady(targetDir, AsrEngineKind.WHISPER))
        assertTrue(ModelFiles.isReady(siblingDir, AsrEngineKind.NEMO_CTC))

        val freedMb = ModelFiles.deleteModelFiles(targetDir)
        assertEquals(3L, freedMb)
        assertFalse(ModelFiles.isReady(targetDir, AsrEngineKind.WHISPER))
        assertTrue((targetDir.listFiles() ?: emptyArray()).isEmpty())
        assertTrue("Sibling profile must remain untouched", ModelFiles.isReady(siblingDir, AsrEngineKind.NEMO_CTC))
    }
}
