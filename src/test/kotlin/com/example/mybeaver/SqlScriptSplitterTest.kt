package com.example.mybeaver

import com.example.mybeaver.sql.SqlScriptSplitter
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlScriptSplitterTest {

    @Test
    fun `separa por punto y coma`() {
        assertEquals(listOf("SELECT 1", "SELECT 2"), SqlScriptSplitter.split("SELECT 1; SELECT 2;"))
    }

    @Test
    fun `no corta dentro de textos ni comentarios`() {
        val script = "INSERT INTO t VALUES ('a;b', \"c;d\", `e;f`); -- comentario; con punto y coma\nSELECT 'it''s; ok';"
        assertEquals(
            listOf("INSERT INTO t VALUES ('a;b', \"c;d\", `e;f`)", "-- comentario; con punto y coma\nSELECT 'it''s; ok'"),
            SqlScriptSplitter.split(script)
        )
    }

    @Test
    fun `ignora sentencias vacias y solo comentarios`() {
        assertEquals(listOf("-- nada\n SELECT 1"), SqlScriptSplitter.split(";;  -- nada\n SELECT 1 ;\n-- fin"))
    }

    @Test
    fun `entiende DELIMITER`() {
        val script = """
            DROP PROCEDURE IF EXISTS p;
            DELIMITER $$
            CREATE PROCEDURE p() BEGIN SELECT 1; SELECT 2; END$$
            DELIMITER ;
            CALL p();
        """.trimIndent()
        assertEquals(
            listOf("DROP PROCEDURE IF EXISTS p", "CREATE PROCEDURE p() BEGIN SELECT 1; SELECT 2; END", "CALL p()"),
            SqlScriptSplitter.split(script)
        )
    }
}
