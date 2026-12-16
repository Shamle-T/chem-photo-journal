package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.Fixtures.pick
import com.shamle.chemphotojournal.core.codegen.CodeContext
import com.shamle.chemphotojournal.core.codegen.CodeGenerator
import com.shamle.chemphotojournal.core.codegen.CodeTemplate
import com.shamle.chemphotojournal.core.model.FieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeGeneratorTest {

    private fun ctx(compound: String? = "ADASDA", vararg values: FieldValue) =
        CodeContext(compound, null, Fixtures.fields, values.toList())

    @Test fun `renders the confirmed example code`() {
        val r = CodeGenerator.generate(CodeTemplate.DEFAULT, ctx("ADASDA",
            pick("direction", "Clockwise"), pick("rpm", "7000"), pick("position", "North"),
            pick("time", "20 min"), pick("mode", "Confined")))
        assertEquals("ADASDA-CW7-NV1", r.code)
        assertTrue(r.warnings.isEmpty())
        assertTrue(r.missing.isEmpty())
    }

    @Test fun `anticlockwise south 40 min continuous`() {
        val r = CodeGenerator.generate(CodeTemplate.DEFAULT, ctx("BMO",
            pick("direction", "Anticlockwise"), pick("rpm", "7000"), pick("position", "South"),
            pick("time", "40 min"), pick("mode", "Continuous")))
        assertEquals("BMO-AW7-SC2", r.code)
    }

    @Test fun `missing values collapse separators instead of leaving dashes`() {
        val r = CodeGenerator.generate(CodeTemplate.DEFAULT, ctx("ANA", pick("position", "East"), pick("time", "10 min")))
        assertEquals("ANA-EA", r.code)
        assertEquals(listOf("direction", "rpm", "mode"), r.missing)
    }

    @Test fun `nothing selected yields empty code`() {
        assertEquals("", CodeGenerator.generate(CodeTemplate.DEFAULT, ctx(null)).code)
    }

    @Test fun `option without a confirmed code warns and emits nothing`() {
        val r = CodeGenerator.generate(CodeTemplate.DEFAULT, ctx("DA", pick("direction", "Clockwise"), pick("rpm", "5000")))
        assertEquals("DA-CW", r.code)
        assertTrue(r.warnings.single().contains("5000"))
    }

    @Test fun `template is user configurable including batch and unknown tokens`() {
        val r = CodeGenerator.generate("{batch}_{compound}.{mode}{nope}",
            CodeContext("ADA", "B12", Fixtures.fields, listOf(pick("mode", "Confined"))))
        assertEquals("B12_ADA.1", r.code)
        assertTrue(r.warnings.any { it.contains("nope") })
    }

    @Test fun `editing an option code changes output without code changes`() {
        val edited = Fixtures.fields.map { f ->
            if (f.key != "rpm") f else f.copy(options = f.options.map { if (it.label == "5000") it.copy(code = "5") else it })
        }
        val r = CodeGenerator.generate("{compound}-{rpm}", CodeContext("BOH", null, edited, listOf(pick("rpm", "5000"))))
        assertEquals("BOH-5", r.code)
    }

    @Test fun `multi select codes follow option sort order`() {
        val f = Fixtures.field("direction").copy(dataType = com.shamle.chemphotojournal.core.model.FieldDataType.MULTI_SELECT)
        val fields = Fixtures.fields.map { if (it.id == f.id) f else it }
        val v = FieldValue(f.id, listOf(Fixtures.opt("direction", "Anticlockwise").id, Fixtures.opt("direction", "Clockwise").id))
        assertEquals("CWAW", CodeGenerator.generate("{direction}", CodeContext(null, null, fields, listOf(v))).code)
    }

    @Test fun `tokens are case insensitive`() {
        assertEquals(listOf("compound", "rpm"), CodeTemplate.parse("{Compound}-{RPM}").tokenKeys)
    }
}
