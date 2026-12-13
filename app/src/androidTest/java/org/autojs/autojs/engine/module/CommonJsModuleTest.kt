package org.autojs.autojs.engine.module

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mozilla.javascript.Context
import org.mozilla.javascript.ImporterTopLevel
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.commonjs.module.RequireBuilder
import org.mozilla.javascript.commonjs.module.provider.SoftCachingModuleScriptProvider
import java.io.File

class CommonJsModuleTest {

    private val androidContext = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val temporaryFolder = TemporaryFolder(androidContext.cacheDir)

    @Test
    fun localModulesCanReuseEntryScriptBindings() {
        val directory = temporaryFolder.root
        val modules = temporaryFolder.newFolder("lib")
        File(modules, "log.js").writeText("exports.mark = text => text + '!';")
        File(modules, "a.js").writeText(
            "#!/usr/bin/env node\nconst log = require('./log.js'); exports.tag = log.mark('a');",
        )
        File(modules, "b.js").writeText(
            "let log = require('./log.js'); module.exports = { tag: log.mark('b') }; // no trailing newline",
        )

        Context.enter().use { context ->
            context.isInterpretedMode = true
            context.languageVersion = Context.VERSION_ES6
            val scope = ImporterTopLevel(context)
            ScriptableObject.putProperty(scope, "global", scope)
            ScriptableObject.putProperty(scope, "moduleDirectory", directory.absolutePath)
            val provider = AssetAndUrlModuleSourceProvider(
                androidContext, "modules", listOf(File(File.separator).toURI()),
            )
            val nativeRequire = RequireBuilder()
                .setModuleScriptProvider(SoftCachingModuleScriptProvider(provider))
                .setSandboxed(true)
                .createRequire(context, scope)
            nativeRequire.install(scope)
            context.evaluateString(
                scope, "var runtime = { files: { cwd: () => moduleDirectory } };", "setup", 1, null,
            )
            val module = nativeRequire.call(context, scope, scope, arrayOf("jvm-npm")) as Scriptable
            ScriptableObject.putProperty(scope, "require", ScriptableObject.getProperty(module, "require"))

            val result = context.evaluateString(
                scope,
                """
                const log = 'entry';
                const a = require('./lib/a');
                const b = require('./lib/b');
                [a.tag, b.tag, log, a === require('./lib/a.js')].join(',');
                """.trimIndent(),
                "entry.js", 1, null,
            )
            assertEquals("a!,b!,entry,true", result)
        }
    }
}
