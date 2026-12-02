package org.opira.bookapi.maintenance

import kotlinx.coroutines.runBlocking
import org.opira.bookapi.infrastructure.config.createMongoClient

private const val DEFAULT_ENDPOINT = "mongodb://localhost:27017"
private const val DEFAULT_DATABASE = "books-db"
private const val APPLY_FLAG = "--apply"
private const val DATABASE_FLAG = "--database="

/**
 * Entry point of the collected-books clean-up (see [CollectedBooksCleanup]).
 *
 * Dry run (default):  `./gradlew :book-api-app:cleanCollectedBooks`
 * Apply:              `./gradlew :book-api-app:cleanCollectedBooks -Papply`
 * Elsewhere (the installed distribution): run the class `org.opira.bookapi.maintenance.CleanCollectedBooksKt` with
 * every jar of the distribution's `lib` folder on the class path, and `--apply` only when the dry run looks right.
 *
 * It reads `MONGO_ENDPOINT` like the application does, uses the database `books-db` unless `--database=` says
 * otherwise, and never prints the connection string. It does not run the Flamingock migrations.
 * Back the three collections up first (`mongodump`) before using `--apply`.
 */
fun main(args: Array<String>) = runBlocking {
    val apply = APPLY_FLAG in args
    val database = args.firstOrNull { it.startsWith(DATABASE_FLAG) }?.removePrefix(DATABASE_FLAG) ?: DEFAULT_DATABASE
    val endpoint = System.getenv("MONGO_ENDPOINT") ?: DEFAULT_ENDPOINT

    println("Collected-books clean-up on database '$database' (${if (apply) "APPLY" else "dry run"})")
    createMongoClient(endpoint).use { client ->
        println(CollectedBooksCleanup(client.getDatabase(database)).run(apply).toText())
    }
}
