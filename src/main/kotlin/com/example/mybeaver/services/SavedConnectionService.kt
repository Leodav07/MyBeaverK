package com.example.mybeaver.services

import com.example.mybeaver.dto.ConnectionInfodto
import com.example.mybeaver.dto.ConnectionSummary
import com.example.mybeaver.dto.SaveConnectionRequest
import com.example.mybeaver.dto.SessionInfo
import com.example.mybeaver.exceptions.ConnectionNotFoundException
import com.example.mybeaver.exceptions.DuplicateConnectionException
import com.example.mybeaver.exceptions.InvalidConnectionDataException
import com.example.mybeaver.models.ConnectionModel
import com.example.mybeaver.security.PasswordCipher
import com.example.mybeaver.storage.ConnectionStorage
import com.example.mybeaver.storage.SessionConnections
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class SavedConnectionService(
    private val storage: ConnectionStorage,
    private val cipher: PasswordCipher,
    private val connectionService: ConnectionService,
    private val sessions: SessionConnections
) {

    fun list(): List<ConnectionSummary> {
        val result = mutableListOf<ConnectionSummary>()
        for (model in storage.loadConnections()) {
            result.add(toSummary(model))
        }
        return result
    }

    fun save(request: SaveConnectionRequest): ConnectionSummary {
        val name = request.name.trim()
        val host = request.host.trim()
        val username = request.username.trim()
        validate(name, host, request.port, username)

        for (existing in storage.loadConnections()) {
            if (existing.name.equals(name, ignoreCase = true)) {
                throw DuplicateConnectionException(name)
            }
        }

        val model = ConnectionModel(
            id = UUID.randomUUID().toString(),
            name = name,
            host = host,
            port = request.port,
            username = username,
            password = cipher.encrypt(request.password)
        )
        storage.addConnection(model)
        return toSummary(model)
    }

    fun delete(id: String) {
        if (!storage.removeConnection(id)) {
            throw ConnectionNotFoundException(id)
        }
    }

    fun connect(id: String): List<String> {
        val saved = storage.searchConnection(id) ?: throw ConnectionNotFoundException(id)
        val password = cipher.decrypt(saved.password)
        return connectionService.listDatabases(ConnectionInfodto(saved.host, saved.port, saved.username, password))
    }

    fun openSession(dto: ConnectionInfodto): SessionInfo {
        validate("sesion", dto.host.trim(), dto.port, dto.username.trim())
        val databases = connectionService.listDatabases(dto)
        val model = sessions.add(dto)
        return SessionInfo(model.id, model.name, databases)
    }

    fun closeSession(id: String) {
        sessions.remove(id)
    }

    private fun validate(name: String, host: String, port: Int, username: String) {
        if (name.isEmpty()) {
            throw InvalidConnectionDataException("El nombre es obligatorio.")
        }
        if (host.isEmpty()) {
            throw InvalidConnectionDataException("El servidor es obligatorio.")
        }
        if (port < 1 || port > 65535) {
            throw InvalidConnectionDataException("El puerto debe estar entre 1 y 65535.")
        }
        if (username.isEmpty()) {
            throw InvalidConnectionDataException("El usuario es obligatorio.")
        }
    }

    private fun toSummary(model: ConnectionModel): ConnectionSummary {
        return ConnectionSummary(model.id, model.name, model.host, model.port, model.username)
    }
}
