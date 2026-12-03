package dev.sectile.kernel.plugin.metadata.library

class LibrariesRequest {
    val requestedRepositories: Set<Repository>
        field = linkedSetOf<Repository>()

    val requestedDependencies: Set<Dependency>
        field = linkedSetOf<Dependency>()

    fun repository(url: String) {
        requestedRepositories += Repository(url)
    }

    fun repository(repository: Repository) {
        requestedRepositories += repository
    }

    fun dependency(
        group: String,
        artifact: String,
        version: String,
        alias: String? = null,
    ) {
        val finalAlias = alias ?: "$group:$artifact"

        require(requestedDependencies.none { it.alias == finalAlias }) {
            "Dependency alias '$finalAlias' is already registered"
        }

        requestedDependencies +=
            Dependency(
                alias = finalAlias,
                group = group,
                artifact = artifact,
                version = version,
            )
    }

    fun dependency(
        notation: String,
        alias: String? = null,
    ) {
        val dependency = Dependency.parse(notation, alias)

        require(requestedDependencies.none { it.alias == dependency.alias }) {
            "Dependency alias '${dependency.alias}' is already registered"
        }

        requestedDependencies += dependency
    }
}
