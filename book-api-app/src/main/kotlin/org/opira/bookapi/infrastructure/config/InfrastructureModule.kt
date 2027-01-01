package org.opira.bookapi.infrastructure.config

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.storage.Storage
import io.ktor.server.plugins.di.DependencyRegistry

fun DependencyRegistry.infrastructureModule(config: AppConfig, closeWhenStopped: (AutoCloseable) -> Unit) {
    // Database
    provide {
        createMongoDatabase(
            connectionString = config.databaseEndpoint,
            databaseName = "books-db",
            closeWhenStopped = closeWhenStopped
        )
    }

    // Supabase Storage
    provide {
        createSupabaseClient(supabaseUrl = config.supabaseDomain, supabaseKey = config.supabaseServiceRoleKey) {
            install(Storage)
            install(Auth) {
                sessionManager = MemorySessionManager()
                autoLoadFromStorage = false
            }
        }.also { closeWhenStopped(AutoCloseable(it.httpClient::close)) }
    }
}

