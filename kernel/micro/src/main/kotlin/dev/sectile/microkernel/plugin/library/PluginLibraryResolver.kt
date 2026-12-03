package dev.sectile.microkernel.plugin.library

import dev.sectile.kernel.plugin.metadata.library.Dependency
import dev.sectile.kernel.plugin.metadata.library.LibrariesRequest
import dev.sectile.kernel.plugin.metadata.library.Repository
import dev.sectile.microkernel.plugin.library.exception.PluginLibraryResolutionException
import java.net.URI
import java.net.URL
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

class PluginLibraryResolver(
    private val libraryPathResolver: LibraryPathResolver,
) {

    private val locks = ConcurrentHashMap<Path, Any>()
    private val httpClient: HttpClient by lazy {
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }

    fun resolve(request: LibrariesRequest): List<URL> {
        val dependencies = request.requestedDependencies

        if (dependencies.isEmpty()) {
            return emptyList()
        }

        val repositories =
            request.requestedRepositories.ifEmpty {
                listOf(Repository.MAVEN_CENTRAL)
            }

        return dependencies.map { dependency ->
            resolveDependency(dependency, repositories).toUri().toURL()
        }
    }

    private fun resolveDependency(
        dependency: Dependency,
        repositories: Collection<Repository>,
    ): Path {
        val dependencyPath = libraryPathResolver.resolveDependencyFilePath(dependency)

        if (isValidJar(dependencyPath)) {
            return dependencyPath
        }

        val lock = locks.computeIfAbsent(dependencyPath) { Any() }
        synchronized(lock) {
            try {
                if (isValidJar(dependencyPath)) {
                    return dependencyPath
                }
                return tryDownloadFromRepositories(dependencyPath, repositories, dependency)
            } finally {
                locks.remove(dependencyPath)
            }
        }
    }

    private fun tryDownloadFromRepositories(
        dependencyPath: Path,
        repositories: Collection<Repository>,
        dependency: Dependency,
    ): Path {
        val failures = mutableListOf<String>()

        for (repository in repositories) {
            val uri = libraryPathResolver.resolveHTTPDownloadURI(dependency, repository)
            val temporaryPath =
                dependencyPath.resolveSibling(
                    dependencyPath.fileName.toString() + ".tmp-" + System.nanoTime(),
                )

            try {
                downloadJar(uri, temporaryPath)
                moveAtomicallyOrReplace(temporaryPath, dependencyPath)
                return dependencyPath
            } catch (error: Exception) {
                failures += "${repository.url}: ${error.message ?: error::class.simpleName}"
                Files.deleteIfExists(temporaryPath)
            }
        }

        throw PluginLibraryResolutionException(
            buildString {
                appendLine("Could not resolve dependency '${dependency.notation}'.")
                appendLine("Tried repositories:")
                for ((url) in repositories) {
                    appendLine(url)
                }
                if (failures.isNotEmpty()) {
                    appendLine("Failures:")
                    for (failure in failures) {
                        appendLine("- $failure")
                    }
                }
            },
        )
    }

    private fun downloadJar(
        uri: URI,
        destination: Path,
    ) {
        destination.parent?.let { Files.createDirectories(it) }

        val request =
            HttpRequest
                .newBuilder(uri)
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "Sectile-Library-Resolver")
                .GET()
                .build()

        val response =
            httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofFile(destination),
            )

        val statusCode = response.statusCode()

        if (statusCode != 200) {
            throw PluginLibraryResolutionException(
                "HTTP $statusCode while downloading $uri into $destination",
            )
        }

        if (!isValidJar(destination)) {
            throw PluginLibraryResolutionException(
                "Downloaded file is not a valid jar: $uri into $destination",
            )
        }
    }

    private fun moveAtomicallyOrReplace(
        source: Path,
        destination: Path,
    ) {
        try {
            Files.move(
                source,
                destination,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source,
                destination,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun isValidJar(path: Path): Boolean {
        return Files.isRegularFile(path) && try {
            if (Files.size(path) <= 0L) return false
            ZipFile(path.toFile()).use { true }
        } catch (_: Exception) {
            false
        }
    }
}
