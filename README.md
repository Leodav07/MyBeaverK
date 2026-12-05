# MyBeaver

A web-based administration tool for MySQL, inspired by DBeaver. Connect to any MySQL server, browse every type of database object, read its DDL, create tables and views visually, and run SQL scripts from the browser.

Built with **Kotlin**, **Spring Boot**, and plain **JDBC**. No ORM is used: every query and every piece of metadata comes straight from the MySQL server.

<!-- Add a screenshot or GIF of the workspace here -->
<!-- ![MyBeaver workspace](docs/screenshot.png) -->

## Features

- **Connections:** connect with any MySQL user. Save several connections for later; passwords are encrypted with **AES-GCM** before they are written to disk.
- **Object explorer:** a tree of databases, tables, columns, views, procedures, functions, triggers, events, indexes, auto-increment sequences, tablespaces, and users.
- **DDL viewer:** generates the `CREATE` statement of any object from the server's metadata, and exports it as a `.sql` file.
- **Visual designer:** create tables (columns, types, keys, defaults) and views from a form.
- **SQL editor:** run `SELECT` queries and multi-statement DDL/DML scripts, with support for `DELIMITER` blocks. Open and save `.sql` files.
- **Clear errors:** a global exception handler turns MySQL errors and missing privileges into readable messages.

## Tech stack

| Layer | Technology |
|---|---|
| Language | Kotlin 2.4 (Java 21) |
| Framework | Spring Boot 4.2 (Web MVC, Thymeleaf) |
| Database access | JDBC with MySQL Connector/J |
| Frontend | HTML, CSS, and vanilla JavaScript |
| Testing | JUnit 5 + kotlin-test |
| Build | Maven (wrapper included) |

## Architecture

```
src/main/kotlin/com/example/mybeaver/
├── controllers/   REST endpoints for connections and the main page
├── services/      Connection logic and saved-connection management
├── metadata/      Object listing and DDL generation for each object type
├── create/        Visual creation of tables and views
├── sql/           SQL editor: script splitting and execution
├── jdbc/          Connection provider and safe identifier handling
├── storage/       Saved connections (JSON) and in-memory sessions
├── security/      AES-GCM password encryption
├── dto/, models/  Request and response objects
└── exceptions/    Custom exceptions and global error handler
```

The frontend lives in `src/main/resources/` (Thymeleaf template, CSS, and JavaScript modules) and talks to the backend through a REST API under `/api`.

## Getting started

### Requirements

- Java 21
- A MySQL 8 server you can connect to

### Run

1. Create an AES key (32 bytes, Base64) and store it in the `APP_ENCRYPTION_KEY` environment variable. This key encrypts saved passwords.

   **PowerShell**
   ```powershell
   $env:APP_ENCRYPTION_KEY = [Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Max 256 }))
   ```

   **Linux / macOS**
   ```bash
   export APP_ENCRYPTION_KEY=$(openssl rand -base64 32)
   ```

2. Start the application:
   ```bash
   ./mvnw spring-boot:run
   ```

3. Open <http://localhost:8080>.

Saved connections are stored in `data/connections.json`, with each password encrypted.

### Run the tests

```bash
./mvnw test
```

## How the metadata is read

The tool reads metadata with `SHOW` statements and system tables instead of `information_schema`.

| Object | Listing | DDL |
|---|---|---|
| Databases | `SHOW DATABASES` | – |
| Tables | `SHOW FULL TABLES WHERE Table_type='BASE TABLE'` | `SHOW CREATE TABLE` |
| Columns | `SHOW FULL COLUMNS FROM t` | – |
| Views | `SHOW FULL TABLES WHERE Table_type='VIEW'` | `SHOW CREATE VIEW` |
| Procedures | `SHOW PROCEDURE STATUS WHERE Db = ?` | `SHOW CREATE PROCEDURE` |
| Functions | `SHOW FUNCTION STATUS WHERE Db = ?` | `SHOW CREATE FUNCTION` |
| Triggers | `SHOW TRIGGERS` | `SHOW CREATE TRIGGER` |
| Events | `SHOW EVENTS` | `SHOW CREATE EVENT` |
| Indexes | `SHOW INDEX FROM t` | Rebuilt as `CREATE INDEX` / `ADD PRIMARY KEY` |
| Sequences | `AUTO_INCREMENT` columns from `SHOW CREATE TABLE` | Rebuilt as `ALTER TABLE ... AUTO_INCREMENT = n` |
| Tablespaces | `performance_schema.file_instances` + `SHOW VARIABLES` | Rebuilt as `CREATE TABLESPACE` (general tablespaces) |
| Users | `SELECT User, Host FROM mysql.user` | `SHOW CREATE USER` + `SHOW GRANTS FOR` |

## Design notes and MySQL limitations

- **Packages:** MySQL has no `CREATE PACKAGE` (an Oracle PL/SQL feature). Related routines are grouped by database instead.
- **Sequences:** MySQL has no `CREATE SEQUENCE`. Its equivalent is an `AUTO_INCREMENT` column. The next value is read from `SHOW CREATE TABLE`, which is exact, rather than from `SHOW TABLE STATUS`, which can return cached statistics.
- **Tablespaces:** only *general* tablespaces can be rebuilt with `CREATE TABLESPACE`. System, undo, and temporary tablespaces are defined by server variables and are shown as comments.
- **Server-level objects:** users and tablespaces belong to the server, not to a database, so they appear the same in every database. Listing users requires read access to `mysql.user`; otherwise the app returns a clear 403 error.
- **Modifying routines:** MySQL cannot change the body of a procedure, function, trigger, event, or index with `ALTER`, so the tool uses `DROP` + `CREATE`. Views use `CREATE OR REPLACE VIEW`, and tables use `ALTER TABLE`.
- **Scripts:** if a statement fails, execution stops and earlier statements stay applied, because MySQL commits DDL implicitly. Results are capped at 5,000 rows.

## Author

**Leonardo López**, Computer Systems Engineering student at UNITEC (Honduras).
