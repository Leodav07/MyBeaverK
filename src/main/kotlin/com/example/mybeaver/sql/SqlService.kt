package com.example.mybeaver.sql

import com.example.mybeaver.exceptions.InvalidConnectionDataException
import com.example.mybeaver.jdbc.ConnectionProvider
import org.springframework.stereotype.Service
import java.sql.Connection
import java.sql.SQLException

@Service
class SqlService(private val provider: ConnectionProvider) {

    fun execute(connectionId: String, request: SqlRequest): ScriptResult {
        val statements = SqlScriptSplitter.split(request.sql)
        if (statements.isEmpty()) {
            throw InvalidConnectionDataException("No hay ninguna sentencia para ejecutar.")
        }

        var maxRows = request.maxRows
        if (maxRows < 1) maxRows = 1
        if (maxRows > 5000) maxRows = 5000

        val results = mutableListOf<StatementResult>()
        var failed = false
        val scriptStart = System.currentTimeMillis()

        provider.open(connectionId, request.database).use { con ->
            for (i in statements.indices) {
                val sql = statements[i]
                val number = i + 1
                val start = System.currentTimeMillis()
                try {
                    results.add(runStatement(con, number, sql, maxRows))
                } catch (e: SQLException) {
                    val message = "Error ${e.errorCode} (${e.sqlState}): ${e.message}"
                    val elapsed = System.currentTimeMillis() - start
                    results.add(StatementResult(number, sql.take(300), ResultKind.ERROR, message = message, elapsedMs = elapsed))
                    failed = true
                    break
                }
            }
        }

        val totalMs = System.currentTimeMillis() - scriptStart
        return ScriptResult(results, failed, totalMs)
    }

    private fun runStatement(con: Connection, number: Int, sql: String, maxRows: Int): StatementResult {
        val start = System.currentTimeMillis()

        con.createStatement().use { st ->
            st.maxRows = maxRows + 1
            val hasResultSet = st.execute(sql)

            if (!hasResultSet) {
                val elapsed = System.currentTimeMillis() - start
                return StatementResult(number, sql.take(300), ResultKind.UPDATE, updateCount = st.updateCount, elapsedMs = elapsed)
            }

            val rs = st.resultSet
            val columnCount = rs.metaData.columnCount
            val columns = mutableListOf<String>()
            for (c in 1..columnCount) {
                columns.add(rs.metaData.getColumnLabel(c))
            }

            val rows = mutableListOf<List<String?>>()
            var truncated = false
            while (rs.next()) {
                if (rows.size == maxRows) {
                    truncated = true
                    break
                }
                val row = mutableListOf<String?>()
                for (c in 1..columnCount) {
                    row.add(rs.getString(c))
                }
                rows.add(row)
            }

            val elapsed = System.currentTimeMillis() - start
            return StatementResult(number, sql.take(300), ResultKind.RESULT_SET, columns, rows, truncated, elapsedMs = elapsed)
        }
    }
}
