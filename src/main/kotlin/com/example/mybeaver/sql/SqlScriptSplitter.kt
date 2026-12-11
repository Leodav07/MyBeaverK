package com.example.mybeaver.sql

object SqlScriptSplitter {

    fun split(script: String): List<String> {
        val statements = mutableListOf<String>()
        var delimiter = ";"
        var current = StringBuilder()
        var openQuote: Char? = null

        for (line in script.lines()) {
            val trimmed = line.trim()

            if (openQuote == null && !hasCode(current.toString()) && trimmed.uppercase().startsWith("DELIMITER ")) {
                delimiter = trimmed.substring(10).trim()
                continue
            }

            var i = 0
            while (i < line.length) {
                val c = line[i]

                if (openQuote != null) {
                    current.append(c)
                    if (c == '\\' && i + 1 < line.length) {
                        current.append(line[i + 1])
                        i++
                    } else if (c == openQuote) {
                        openQuote = null
                    }
                } else if (c == '\'' || c == '"' || c == '`') {
                    openQuote = c
                    current.append(c)
                } else if (c == '#' || line.startsWith("--", i)) {
                    current.append(line.substring(i))
                    break
                } else if (line.startsWith(delimiter, i)) {
                    addStatement(statements, current.toString())
                    current = StringBuilder()
                    i += delimiter.length
                    continue
                } else {
                    current.append(c)
                }
                i++
            }
            current.append('\n')
        }
        addStatement(statements, current.toString())
        return statements
    }

    private fun addStatement(statements: MutableList<String>, text: String) {
        if (hasCode(text)) {
            statements.add(text.trim())
        }
    }

    private fun hasCode(text: String): Boolean {
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("--") && !trimmed.startsWith("#")) {
                return true
            }
        }
        return false
    }
}
