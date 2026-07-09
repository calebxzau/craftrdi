package calebxzau.craftrdi.server.master.plugins

import io.ktor.http.ContentType
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.deflate
import io.ktor.server.plugins.compression.excludeContentType
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.matchContentType
import io.ktor.server.plugins.compression.zstd.zstd

fun Application.configureCompression() {
    install(Compression) {
        val contentTypes = arrayOf(
            ContentType.Text.Any,
            ContentType.Application.Json,
            ContentType.Application.JavaScript,
            ContentType.Application.Xml,
            ContentType.Application.Xml_Dtd,
            ContentType.Application.Yaml,
            ContentType.Application.FormUrlEncoded,
            ContentType.Application.Wasm
        )

        gzip {
            matchContentType(*contentTypes)
            excludeContentType(ContentType.Text.EventStream)
        }
        deflate {
            matchContentType(*contentTypes)
            excludeContentType(ContentType.Text.EventStream)
        }
        zstd(level = 3) {
            matchContentType(*contentTypes)
            excludeContentType(ContentType.Text.EventStream)
        }
    }
}
