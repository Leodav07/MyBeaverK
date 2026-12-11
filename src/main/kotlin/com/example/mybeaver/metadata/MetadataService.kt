package com.example.mybeaver.metadata

import com.example.mybeaver.exceptions.InvalidConnectionDataException
import com.example.mybeaver.exceptions.NotApplicableException
import com.example.mybeaver.exceptions.ObjectNotFoundException
import com.example.mybeaver.exceptions.PermissionDeniedException
import com.example.mybeaver.jdbc.ConnectionProvider
import com.example.mybeaver.jdbc.SqlNames
import org.springframework.stereotype.Service
import java.sql.Connection

@Service
class MetadataService(private val provider: ConnectionProvider) {

    fun listDatabases(connectionId: String): List<String> {
        provider.open(connectionId).use { con ->
            return firstColumn(con, "SHOW DATABASES")
        }
    }

    fun listObjects(connectionId: String, database: String, type: ObjectType): List<DbObject> {
        if (!type.supported) {
            throw NotApplicableException(type.note ?: "Este objeto no existe en MySQL.")
        }
        provider.open(connectionId, database).use { con ->
            return when (type) {
                ObjectType.TABLE -> tableNames(con, "BASE TABLE").map { DbObject(it, "TABLE") }
                ObjectType.VIEW -> tableNames(con, "VIEW").map { DbObject(it, "VIEW") }
                ObjectType.PROCEDURE -> listRoutines(con, "PROCEDURE", database)
                ObjectType.FUNCTION -> listRoutines(con, "FUNCTION", database)
                ObjectType.TRIGGER -> listTriggers(con)
                ObjectType.EVENT -> listEvents(con)
                ObjectType.INDEX -> listAllIndexes(con)
                ObjectType.SEQUENCE -> listSequences(con)
                ObjectType.TABLESPACE -> listTablespaces(con)
                ObjectType.USER -> listUsers(con)
                ObjectType.PACKAGE -> emptyList()
            }
        }
    }

    fun ddl(connectionId: String, database: String, type: ObjectType, name: String, table: String?): String {
        if (!type.supported) {
            throw NotApplicableException(type.note ?: "Este objeto no existe en MySQL.")
        }
        provider.open(connectionId, database).use { con ->
            val quoted = SqlNames.quote(name)
            return when (type) {
                ObjectType.TABLE -> showCreate(con, "SHOW CREATE TABLE $quoted", "Create Table", name) + ";"
                ObjectType.VIEW -> showCreate(con, "SHOW CREATE VIEW $quoted", "Create View", name) + ";"
                ObjectType.PROCEDURE -> withDelimiter(showCreate(con, "SHOW CREATE PROCEDURE $quoted", "Create Procedure", name))
                ObjectType.FUNCTION -> withDelimiter(showCreate(con, "SHOW CREATE FUNCTION $quoted", "Create Function", name))
                ObjectType.TRIGGER -> withDelimiter(showCreate(con, "SHOW CREATE TRIGGER $quoted", "SQL Original Statement", name))
                ObjectType.EVENT -> withDelimiter(showCreate(con, "SHOW CREATE EVENT $quoted", "Create Event", name))
                ObjectType.INDEX -> {
                    if (table == null) throw InvalidConnectionDataException("Falta la tabla del índice.")
                    indexDdl(con, table, name)
                }
                ObjectType.SEQUENCE -> sequenceDdl(con, name)
                ObjectType.USER -> userDdl(con, name)
                ObjectType.TABLESPACE -> tablespaceDdl(con, name)
                ObjectType.PACKAGE -> ""
            }
        }
    }

    fun listColumns(connectionId: String, database: String, table: String): List<ColumnInfo> {
        provider.open(connectionId, database).use { con ->
            return listColumns(con, table)
        }
    }

    fun listIndexes(connectionId: String, database: String, table: String): List<IndexInfo> {
        provider.open(connectionId, database).use { con ->
            return readIndexes(con, table)
        }
    }

    private fun firstColumn(con: Connection, sql: String): List<String> {
        val result = mutableListOf<String>()
        con.createStatement().use { st ->
            val rs = st.executeQuery(sql)
            while (rs.next()) {
                result.add(rs.getString(1))
            }
        }
        return result
    }

    private fun tableNames(con: Connection, tableType: String): List<String> {
        return firstColumn(con, "SHOW FULL TABLES WHERE Table_type = '$tableType'")
    }

    private fun listRoutines(con: Connection, kind: String, database: String): List<DbObject> {
        val result = mutableListOf<DbObject>()
        con.prepareStatement("SHOW $kind STATUS WHERE Db = ?").use { ps ->
            ps.setString(1, database)
            val rs = ps.executeQuery()
            while (rs.next()) {
                result.add(DbObject(rs.getString("Name"), kind, "Definer: " + rs.getString("Definer")))
            }
        }
        return result
    }

    private fun listTriggers(con: Connection): List<DbObject> {
        val result = mutableListOf<DbObject>()
        con.createStatement().use { st ->
            val rs = st.executeQuery("SHOW TRIGGERS")
            while (rs.next()) {
                val table = rs.getString("Table")
                val detail = rs.getString("Timing") + " " + rs.getString("Event") + " ON " + table
                result.add(DbObject(rs.getString("Trigger"), "TRIGGER", detail, table))
            }
        }
        return result
    }

    private fun listEvents(con: Connection): List<DbObject> {
        val result = mutableListOf<DbObject>()
        con.createStatement().use { st ->
            val rs = st.executeQuery("SHOW EVENTS")
            while (rs.next()) {
                val detail = rs.getString("Type") + " · " + rs.getString("Status")
                result.add(DbObject(rs.getString("Name"), "EVENT", detail))
            }
        }
        return result
    }

    private fun listUsers(con: Connection): List<DbObject> {
        val result = mutableListOf<DbObject>()
        con.createStatement().use { st ->
            val rs = st.executeQuery("SELECT User, Host FROM mysql.user ORDER BY User, Host")
            while (rs.next()) {
                result.add(DbObject(rs.getString("User") + "@" + rs.getString("Host"), "USER"))
            }
        }
        return result
    }

    private fun listColumns(con: Connection, table: String): List<ColumnInfo> {
        val result = mutableListOf<ColumnInfo>()
        con.createStatement().use { st ->
            val rs = st.executeQuery("SHOW FULL COLUMNS FROM " + SqlNames.quote(table))
            while (rs.next()) {
                result.add(
                    ColumnInfo(
                        name = rs.getString("Field"),
                        type = rs.getString("Type"),
                        nullable = rs.getString("Null") == "YES",
                        key = rs.getString("Key") ?: "",
                        default = rs.getString("Default"),
                        extra = rs.getString("Extra") ?: "",
                        comment = rs.getString("Comment") ?: ""
                    )
                )
            }
        }
        return result
    }

    private fun readIndexes(con: Connection, table: String): List<IndexInfo> {
        val indexes = mutableMapOf<String, IndexInfo>()
        con.createStatement().use { st ->
            val rs = st.executeQuery("SHOW INDEX FROM " + SqlNames.quote(table))
            while (rs.next()) {
                val name = rs.getString("Key_name")
                val column = rs.getString("Column_name") ?: "(expresión)"
                val existing = indexes[name]
                if (existing == null) {
                    val unique = rs.getInt("Non_unique") == 0
                    indexes[name] = IndexInfo(name, unique, listOf(column), rs.getString("Index_type"))
                } else {
                    indexes[name] = existing.copy(columns = existing.columns + column)
                }
            }
        }
        return indexes.values.toList()
    }

    private fun listAllIndexes(con: Connection): List<DbObject> {
        val result = mutableListOf<DbObject>()
        for (table in tableNames(con, "BASE TABLE")) {
            for (index in readIndexes(con, table)) {
                val kind = if (index.name == "PRIMARY") "PRIMARY KEY" else if (index.unique) "UNIQUE" else index.type
                val detail = table + " · " + kind + " (" + index.columns.joinToString(", ") + ")"
                result.add(DbObject(index.name, "INDEX", detail, table))
            }
        }
        return result
    }

    private fun indexDdl(con: Connection, table: String, indexName: String): String {
        val index = readIndexes(con, table).find { it.name == indexName }
            ?: throw ObjectNotFoundException("$table.$indexName")

        val columns = index.columns.joinToString(", ") { SqlNames.quote(it) }
        val quotedTable = SqlNames.quote(table)
        val quotedIndex = SqlNames.quote(indexName)

        if (indexName == "PRIMARY") {
            return "ALTER TABLE $quotedTable ADD PRIMARY KEY ($columns);"
        }
        if (index.type == "FULLTEXT") {
            return "CREATE FULLTEXT INDEX $quotedIndex ON $quotedTable ($columns);"
        }
        if (index.unique) {
            return "CREATE UNIQUE INDEX $quotedIndex ON $quotedTable ($columns);"
        }
        return "CREATE INDEX $quotedIndex ON $quotedTable ($columns);"
    }

    private fun autoIncrementColumn(con: Connection, table: String): ColumnInfo? {
        return listColumns(con, table).find { it.extra.contains("auto_increment") }
    }

    private fun nextAutoIncrement(con: Connection, table: String): String {
        val ddl = showCreate(con, "SHOW CREATE TABLE " + SqlNames.quote(table), "Create Table", table)
        if (!ddl.contains("AUTO_INCREMENT=")) {
            return "1"
        }
        return ddl.substringAfterLast("AUTO_INCREMENT=").substringBefore(" ")
    }

    private fun listSequences(con: Connection): List<DbObject> {
        val result = mutableListOf<DbObject>()
        for (table in tableNames(con, "BASE TABLE")) {
            val column = autoIncrementColumn(con, table) ?: continue
            val next = nextAutoIncrement(con, table)
            result.add(DbObject(table, "SEQUENCE", "columna ${column.name} · siguiente valor $next", table))
        }
        return result
    }

    private fun sequenceDdl(con: Connection, table: String): String {
        val column = autoIncrementColumn(con, table) ?: throw ObjectNotFoundException(table)
        val next = nextAutoIncrement(con, table)
        val quotedTable = SqlNames.quote(table)
        val nullText = if (column.nullable) "NULL" else "NOT NULL"

        return "-- MySQL no tiene CREATE SEQUENCE: el generador es la columna AUTO_INCREMENT.\n" +
            "-- Tabla: $table   Columna: ${column.name}   Siguiente valor: $next\n" +
            "ALTER TABLE $quotedTable MODIFY ${SqlNames.quote(column.name)} ${column.type} $nullText AUTO_INCREMENT;\n" +
            "ALTER TABLE $quotedTable AUTO_INCREMENT = $next;"
    }

    private fun userDdl(con: Connection, account: String): String {
        val at = account.lastIndexOf('@')
        if (at < 0) {
            throw InvalidConnectionDataException("El usuario debe tener la forma usuario@host.")
        }
        val user = account.substring(0, at)
        val host = account.substring(at + 1)

        var create = ""
        con.prepareStatement("SHOW CREATE USER ?@?").use { ps ->
            ps.setString(1, user)
            ps.setString(2, host)
            val rs = ps.executeQuery()
            if (!rs.next()) throw ObjectNotFoundException(account)
            create = rs.getString(1)
        }

        var grants = ""
        con.prepareStatement("SHOW GRANTS FOR ?@?").use { ps ->
            ps.setString(1, user)
            ps.setString(2, host)
            val rs = ps.executeQuery()
            while (rs.next()) {
                grants += rs.getString(1) + ";\n"
            }
        }
        return "$create;\n\n-- Privilegios (SHOW GRANTS)\n$grants"
    }

    private fun listTablespaces(con: Connection): List<DbObject> {
        val datadir = variable(con, "datadir").replace('\\', '/')
        val files = firstColumn(
            con,
            "SELECT FILE_NAME FROM performance_schema.file_instances " +
                "WHERE EVENT_NAME = 'wait/io/file/innodb/innodb_data_file' ORDER BY FILE_NAME"
        )

        val result = mutableListOf<DbObject>()
        val names = mutableListOf<String>()
        for (file in files) {
            var path = file.replace('\\', '/')
            if (path.startsWith(datadir, ignoreCase = true)) {
                path = path.substring(datadir.length)
            }
            val name = path.removePrefix("./").substringBeforeLast('.')
            if (name !in names) {
                names.add(name)
                result.add(DbObject(name, "TABLESPACE", tablespaceKind(name) + " · " + file))
            }
        }
        return result
    }

    private fun tablespaceKind(name: String): String {
        return when {
            name.startsWith("ibdata") -> "Sistema"
            name.startsWith("ibtmp") || name.startsWith("#innodb_temp") -> "Temporal"
            name.startsWith("undo") -> "Undo"
            name == "mysql" -> "Diccionario de datos"
            name.contains("/") -> "Archivo por tabla"
            else -> "General"
        }
    }

    private fun tablespaceDdl(con: Connection, name: String): String {
        val kind = tablespaceKind(name)
        val header = "-- Tablespace: $name\n-- Tipo: $kind\n"

        if (kind == "General") {
            return header + "CREATE TABLESPACE ${SqlNames.quote(name)} ADD DATAFILE ${SqlNames.literal("$name.ibd")} ENGINE = InnoDB;"
        }
        if (kind == "Archivo por tabla") {
            val db = name.substringBefore('/')
            val table = name.substringAfter('/').substringBefore('#')
            val sql = "SHOW CREATE TABLE ${SqlNames.quote(db)}.${SqlNames.quote(table)}"
            return header + "-- MySQL lo crea solo al crear la tabla. Su DDL es el de la tabla:\n" +
                showCreate(con, sql, "Create Table", table) + ";"
        }
        return header + "-- Tablespace interno de MySQL: no tiene sentencia CREATE (lo gestiona el servidor)."
    }

    private fun variable(con: Connection, name: String): String {
        con.prepareStatement("SHOW VARIABLES LIKE ?").use { ps ->
            ps.setString(1, name)
            val rs = ps.executeQuery()
            if (rs.next()) return rs.getString("Value")
        }
        return ""
    }

    private fun showCreate(con: Connection, sql: String, column: String, name: String): String {
        con.createStatement().use { st ->
            val rs = st.executeQuery(sql)
            if (!rs.next()) {
                throw ObjectNotFoundException(name)
            }
            return rs.getString(column) ?: throw PermissionDeniedException(
                "MySQL no devolvió el código de \"$name\": tu usuario no es el DEFINER ni tiene el privilegio SHOW_ROUTINE."
            )
        }
    }

    private fun withDelimiter(body: String): String {
        return "DELIMITER $$\n$body$$\nDELIMITER ;"
    }
}
