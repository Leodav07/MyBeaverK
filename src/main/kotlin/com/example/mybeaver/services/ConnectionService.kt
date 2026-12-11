package com.example.mybeaver.services

import com.example.mybeaver.dto.ConnectionInfodto
import org.springframework.stereotype.Service
import java.sql.DriverManager

@Service
class ConnectionService {

    fun listDatabases(dto: ConnectionInfodto): List<String> {
        val databases = mutableListOf<String>()
        val url = "jdbc:mysql://" + dto.host + ":" + dto.port + "?connectTimeout=5000"

        DriverManager.getConnection(url, dto.username, dto.password).use { con ->
            con.createStatement().use { st ->
                st.executeQuery("SHOW DATABASES").use { rs ->
                    while (rs.next()) {
                        databases.add(rs.getString(1))
                    }
                }
            }
        }
        return databases
    }
}
