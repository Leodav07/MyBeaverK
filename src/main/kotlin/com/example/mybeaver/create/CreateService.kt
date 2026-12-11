package com.example.mybeaver.create

import com.example.mybeaver.exceptions.InvalidConnectionDataException
import com.example.mybeaver.jdbc.ConnectionProvider
import com.example.mybeaver.jdbc.SqlNames
import org.springframework.stereotype.Service

@Service
class CreateService(private val provider: ConnectionProvider) {

    private val allowedTypes = listOf(
        "INT", "BIGINT", "SMALLINT", "TINYINT", "MEDIUMINT", "DECIMAL", "FLOAT", "DOUBLE", "BOOLEAN",
        "VARCHAR", "CHAR", "TEXT", "TINYTEXT", "MEDIUMTEXT", "LONGTEXT",
        "DATE", "DATETIME", "TIMESTAMP", "TIME", "YEAR",
        "JSON", "ENUM", "SET", "BLOB", "MEDIUMBLOB", "LONGBLOB", "BINARY", "VARBINARY"
    )

    private val allowedEngines = listOf("InnoDB", "MyISAM", "MEMORY", "CSV", "ARCHIVE")

    fun createTable(connectionId: String, database: String, request: CreateTableRequest): CreateResult {
        val sql = buildCreateTable(request)
        if (request.execute) {
            run(connectionId, database, sql)
        }
        return CreateResult("$sql;", request.execute)
    }

    fun createView(connectionId: String, database: String, request: CreateViewRequest): CreateResult {
        val sql = buildCreateView(request)
        if (request.execute) {
            run(connectionId, database, sql)
        }
        return CreateResult("$sql;", request.execute)
    }

    private fun run(connectionId: String, database: String, sql: String) {
        provider.open(connectionId, database).use { con ->
            con.createStatement().use { st ->
                st.execute(sql)
            }
        }
    }

    fun buildCreateTable(request: CreateTableRequest): String {
        val table = request.name.trim()
        if (table.isEmpty()) {
            throw InvalidConnectionDataException("Escribe el nombre de la tabla.")
        }
        if (request.columns.isEmpty()) {
            throw InvalidConnectionDataException("La tabla necesita al menos una columna.")
        }

        val usedNames = mutableListOf<String>()
        for (column in request.columns) {
            val name = column.name.trim()
            if (name.isEmpty()) {
                throw InvalidConnectionDataException("Hay columnas sin nombre.")
            }
            if (usedNames.contains(name.lowercase())) {
                throw InvalidConnectionDataException("La columna \"$name\" está repetida.")
            }
            usedNames.add(name.lowercase())
        }

        val lines = mutableListOf<String>()
        for (column in request.columns) {
            lines.add(columnSql(column))
        }

        val primaryKeys = mutableListOf<String>()
        for (column in request.columns) {
            if (column.primaryKey) {
                primaryKeys.add(SqlNames.quote(column.name.trim()))
            }
        }
        if (primaryKeys.isNotEmpty()) {
            lines.add("PRIMARY KEY (" + primaryKeys.joinToString(", ") + ")")
        }

        for (column in request.columns) {
            if (column.unique && !column.primaryKey) {
                lines.add("UNIQUE (" + SqlNames.quote(column.name.trim()) + ")")
            }
        }

        val engineText = if (request.engine.isNullOrBlank()) "InnoDB" else request.engine.trim()
        val engine = allowedEngines.find { it.equals(engineText, ignoreCase = true) }
            ?: throw InvalidConnectionDataException("Motor no soportado: $engineText")

        var sql = "CREATE TABLE " + SqlNames.quote(table) + " (\n  " + lines.joinToString(",\n  ") + "\n) ENGINE=$engine"
        val comment = request.comment?.trim()
        if (!comment.isNullOrEmpty()) {
            sql += " COMMENT=" + SqlNames.literal(comment)
        }
        return sql
    }

    private fun columnSql(column: ColumnDefinition): String {
        val name = column.name.trim()
        val type = column.type.trim().uppercase()
        if (type !in allowedTypes) {
            throw InvalidConnectionDataException("Tipo de dato no soportado: ${column.type}")
        }

        var sql = SqlNames.quote(name) + " " + type

        if (type == "ENUM" || type == "SET") {
            val values = mutableListOf<String>()
            for (value in (column.length ?: "").split(",")) {
                if (value.trim().isNotEmpty()) {
                    values.add(SqlNames.literal(value.trim()))
                }
            }
            if (values.isEmpty()) {
                throw InvalidConnectionDataException("$type necesita valores separados por coma (columna $name).")
            }
            sql += "(" + values.joinToString(",") + ")"
        } else {
            val length = (column.length ?: "").replace(" ", "")
            if (length.isNotEmpty()) {
                if (!length.all { it.isDigit() || it == ',' }) {
                    throw InvalidConnectionDataException("Longitud inválida \"$length\" en $name.")
                }
                sql += "($length)"
            } else if (type == "VARCHAR" || type == "VARBINARY") {
                throw InvalidConnectionDataException("El tipo $type necesita longitud (columna $name).")
            }
        }

        if (column.nullable && !column.primaryKey) {
            sql += " NULL"
        } else {
            sql += " NOT NULL"
        }

        val defaultValue = defaultSql(column.defaultValue)
        if (defaultValue != null) {
            sql += " DEFAULT $defaultValue"
        }

        if (column.autoIncrement) {
            sql += " AUTO_INCREMENT"
        }

        val comment = column.comment?.trim()
        if (!comment.isNullOrEmpty()) {
            sql += " COMMENT " + SqlNames.literal(comment)
        }
        return sql
    }

    private fun defaultSql(value: String?): String? {
        val text = value?.trim() ?: return null
        if (text.isEmpty()) {
            return null
        }
        val upper = text.uppercase()
        if (upper == "NULL" || upper == "CURRENT_TIMESTAMP" || upper == "CURRENT_TIMESTAMP()") {
            return upper
        }
        if (text.toDoubleOrNull() != null) {
            return text
        }
        return SqlNames.literal(text)
    }

    fun buildCreateView(request: CreateViewRequest): String {
        val name = request.name.trim()
        if (name.isEmpty()) {
            throw InvalidConnectionDataException("Escribe el nombre de la vista.")
        }

        val select = request.select.trim().trimEnd(';').trim()
        if (select.isEmpty()) {
            throw InvalidConnectionDataException("Escribe la consulta SELECT de la vista.")
        }
        val upper = select.uppercase()
        if (!upper.startsWith("SELECT") && !upper.startsWith("WITH")) {
            throw InvalidConnectionDataException("La definición de una vista debe empezar con SELECT (o WITH).")
        }

        val orReplace = if (request.orReplace) "OR REPLACE " else ""
        return "CREATE ${orReplace}VIEW " + SqlNames.quote(name) + " AS\n" + select
    }
}
