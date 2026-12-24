package com.movtery.zalithlauncher.feature.mod.modpack

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.movtery.zalithlauncher.feature.download.utils.PlatformUtils
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.feature.version.Version
import net.kdt.pojavlaunch.modloaders.modpacks.api.ApiHandler
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packs an instance as a Modrinth (.mrpack) or CurseForge (.zip) modpack.
 * Files the platform knows are only referenced, everything else goes into "overrides".
 */
object ModPackExporter {
    enum class Format { MODRINTH, CURSEFORGE }

    /** Saves are left out on purpose */
    private val FOLDERS = listOf("mods", "config", "defaultconfigs", "kubejs", "scripts", "resourcepacks", "shaderpacks")
    private val FILES = listOf("options.txt", "servers.dat")
    private val REFERENCED = listOf("mods/", "resourcepacks/", "shaderpacks/")

    class Result(val referenced: Int, val bundled: Int, val lookupFailed: Boolean)

    fun export(version: Version, format: Format, output: OutputStream): Result {
        val gameDir = version.getGameDir()
        val files = LinkedHashMap<String, File>()
        (FOLDERS + FILES).forEach { name ->
            File(gameDir, name).walkTopDown()
                .filter { it.isFile }
                .forEach { files[it.relativeTo(gameDir).invariantSeparatorsPath] = it }
        }
        val candidates = files.filterKeys { path ->
            REFERENCED.any { path.startsWith(it) } && (path.endsWith(".jar") || path.endsWith(".zip"))
        }

        var lookupFailed = false
        fun <T> lookup(block: () -> Map<String, T>): Map<String, T> {
            if (candidates.isEmpty()) return emptyMap()
            return runCatching(block).getOrElse {
                Logging.e("ModPackExporter", "Could not look the files up, bundling them instead", it)
                lookupFailed = true
                emptyMap()
            }
        }

        val info = version.getVersionInfo() ?: error("Unknown Minecraft version")
        val name = version.getVersionName()
        val referenced = HashSet<String>()

        val index = JsonObject()
        val indexName: String
        if (format == Format.MODRINTH) {
            indexName = "modrinth.index.json"
            val found = lookup { modrinthFiles(candidates) }
            val list = JsonArray()
            found.forEach { (path, entry) ->
                list.add(entry)
                referenced.add(path)
            }
            index.addProperty("formatVersion", 1)
            index.addProperty("game", "minecraft")
            index.addProperty("versionId", "1.0.0")
            index.addProperty("name", name)
            index.add("files", list)
            index.add("dependencies", JsonObject().apply {
                addProperty("minecraft", info.minecraftVersion)
                info.loaderInfo?.forEach { loader ->
                    val key = when (loader.name.lowercase()) {
                        "forge" -> "forge"
                        "neoforge" -> "neoforge"
                        "fabric" -> "fabric-loader"
                        "quilt" -> "quilt-loader"
                        else -> null
                    }
                    key?.let { addProperty(it, loaderVersion(loader.version, info.minecraftVersion)) }
                }
            })
        } else {
            indexName = "manifest.json"
            val found = lookup { curseForgeFiles(candidates) }
            val list = JsonArray()
            found.forEach { (path, entry) ->
                list.add(entry)
                referenced.add(path)
            }
            val loaders = JsonArray()
            info.loaderInfo?.forEach { loader ->
                val id = loader.name.lowercase()
                if (id in listOf("forge", "neoforge", "fabric", "quilt")) {
                    loaders.add(JsonObject().apply {
                        addProperty("id", "$id-${loaderVersion(loader.version, info.minecraftVersion)}")
                        addProperty("primary", loaders.size() == 0)
                    })
                }
            }
            index.add("minecraft", JsonObject().apply {
                addProperty("version", info.minecraftVersion)
                add("modLoaders", loaders)
            })
            index.addProperty("manifestType", "minecraftModpack")
            index.addProperty("manifestVersion", 1)
            index.addProperty("name", name)
            index.addProperty("version", "1.0.0")
            index.addProperty("author", "")
            index.add("files", list)
            index.addProperty("overrides", "overrides")
        }

        var bundled = 0
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(indexName))
            zip.write(index.toString().toByteArray())
            zip.closeEntry()
            files.forEach { (path, file) ->
                if (path in referenced) return@forEach
                zip.putNextEntry(ZipEntry("overrides/$path"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                bundled++
            }
        }
        return Result(referenced.size, bundled, lookupFailed)
    }

    /** Some installers write "1.20.1-47.2.0", modpacks want only the loader's part */
    private fun loaderVersion(version: String, minecraft: String) = version.removePrefix("$minecraft-")

    private fun hash(file: File, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun post(url: String, body: JsonObject, headers: Map<String, String>? = null): JsonObject =
        JsonParser.parseString(ApiHandler.postRaw(headers, url, body.toString()) ?: error("No response from $url")).asJsonObject

    private fun modrinthFiles(candidates: Map<String, File>): Map<String, JsonObject> {
        val hashes = candidates.mapValues { hash(it.value, "SHA-1") }
        val response = post("https://api.modrinth.com/v2/version_files", JsonObject().apply {
            add("hashes", JsonArray().apply { hashes.values.forEach { add(it) } })
            addProperty("algorithm", "sha1")
        })
        val result = LinkedHashMap<String, JsonObject>()
        hashes.forEach { (path, sha1) ->
            val remote = response.getAsJsonObject(sha1)?.getAsJsonArray("files")
                ?.map { it.asJsonObject }
                ?.firstOrNull { it.getAsJsonObject("hashes").get("sha1").asString == sha1 }
                ?: return@forEach
            result[path] = JsonObject().apply {
                addProperty("path", path)
                add("hashes", remote.getAsJsonObject("hashes"))
                add("downloads", JsonArray().apply { add(remote.get("url").asString) })
                addProperty("fileSize", candidates.getValue(path).length())
            }
        }
        return result
    }

    private fun curseForgeFiles(candidates: Map<String, File>): Map<String, JsonObject> {
        val api = PlatformUtils.createCurseForgeApi()
        val prints = candidates.mapValues { fingerprint(it.value.readBytes()) }
        val response = post("${api.baseUrl}/fingerprints/432", JsonObject().apply {
            add("exactFingerprints", JsonArray().apply { prints.values.forEach { add(it) } })
        }, api.additionalHeaders)
        val matches = response.getAsJsonObject("data").getAsJsonArray("exactMatches")
            .map { it.asJsonObject.getAsJsonObject("file") }
            .associateBy { it.get("fileFingerprint").asLong }
        val result = LinkedHashMap<String, JsonObject>()
        prints.forEach { (path, print) ->
            val match = matches[print] ?: return@forEach
            result[path] = JsonObject().apply {
                addProperty("projectID", match.get("modId").asLong)
                addProperty("fileID", match.get("id").asLong)
                addProperty("required", true)
            }
        }
        return result
    }

    /** CurseForge's file fingerprint: MurmurHash2 (seed 1) of the bytes without whitespace */
    private fun fingerprint(bytes: ByteArray): Long {
        var length = 0
        for (byte in bytes) {
            val value = byte.toInt()
            if (value != 9 && value != 10 && value != 13 && value != 32) bytes[length++] = byte
        }
        val m = 0x5bd1e995
        var hash = 1 xor length
        var i = 0
        fun at(index: Int) = bytes[index].toInt() and 0xff
        while (length - i >= 4) {
            var k = at(i) or (at(i + 1) shl 8) or (at(i + 2) shl 16) or (at(i + 3) shl 24)
            k *= m
            k = k xor (k ushr 24)
            k *= m
            hash = (hash * m) xor k
            i += 4
        }
        val rest = length - i
        if (rest == 3) hash = hash xor (at(i + 2) shl 16)
        if (rest >= 2) hash = hash xor (at(i + 1) shl 8)
        if (rest >= 1) hash = (hash xor at(i)) * m
        hash = hash xor (hash ushr 13)
        hash *= m
        hash = hash xor (hash ushr 15)
        return hash.toLong() and 0xffffffffL
    }
}
