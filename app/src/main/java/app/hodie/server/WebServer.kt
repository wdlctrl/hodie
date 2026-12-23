package app.hodie.server

import android.content.res.AssetManager
import app.hodie.HodieApp
import app.hodie.data.tasks.BadInput
import app.hodie.data.books.OpenReadsImporter
import app.hodie.data.links.DeeprImporter
import app.hodie.data.habits.LoopImporter
import app.hodie.data.tasks.TasksOrgImporter
import app.hodie.export.BackupSummary
import app.hodie.export.InvalidBackup
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.defaultForFilePath
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.RouteScopedPlugin
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.host
import io.ktor.server.request.uri
import io.ktor.server.response.respondRedirect
import io.ktor.server.request.receiveStream
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.io.OutputStream
import java.net.InetAddress

@Serializable data class PairStartResponse(val id: String, val code: String, val expiresAt: Long)
@Serializable data class PairPollResponse(val status: String)
@Serializable data class StatusResponse(val app: String, val version: String, val browser: String)
@Serializable data class ErrorResponse(val error: String)
@Serializable data class RestoreStartResponse(val id: String, val summary: BackupSummary?, val encrypted: Boolean = false)
@Serializable data class RestorePollResponse(val status: String, val error: String? = null)

class WebServer(private val app: HodieApp, val port: Int = HTTPS_PORT, val httpPort: Int = HTTP_PORT) {

    /** O painel de verdade: só em 127.0.0.1, atrás do [TlsProxy]. */
    private var engine: EmbeddedServer<*, *>? = null
    /** Porta 8080 antiga: só redireciona para o https. */
    private var redirect: EmbeddedServer<*, *>? = null
    private var proxy: TlsProxy? = null

    fun start() {
        if (engine != null) return
        try {
            // Já deixa o certificado pronto, para a tela mostrar a impressão digital.
            app.panelTls.identity(Network.localIpv4()?.let(InetAddress::getByName))
            val panel = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
                panelModule(
                    pairing = app.pairing,
                    restore = app.restore,
                    exportFileName = { app.exporter.fileName() },
                    writeExport = { app.exporter.writeBackup(it) },
                    readAsset = { path -> readAsset(app.assets, path) },
                    data = PanelData(
                        app.tasks, app.inbox, TasksOrgImporter(app.db),
                        app.habits, LoopImporter(app.db, onChanged = { app.appScope.launch { app.reminders.check() } }),
                        File(app.cacheDir, "import"),
                        app.books, OpenReadsImporter(app.db, app.exporter.coversDir),
                        app.links, DeeprImporter(app.db, onAdded = app::enrichLinks), app.favicons, app.ui, app.agenda, app.blocks, app.plan, app.backup,
                        app.material, app.lists, app.attachments,
                    ),
                    secureCookie = true,
                )
            }.also { engine = it; it.start(wait = false) }
            val internalPort = runBlocking { panel.engine.resolvedConnectors().first().port }
            proxy = TlsProxy(app.panelTls::sslContext, port, targetPort = { internalPort }, onError = { android.util.Log.d("hodie", "painel https: $it") })
                .also { it.start() }
            redirect = embeddedServer(CIO, port = httpPort, host = "0.0.0.0") { redirectModule(port) }
                .also { it.start(wait = false) }
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    fun stop() {
        proxy?.close()
        proxy = null
        redirect?.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        redirect = null
        engine?.stop(gracePeriodMillis = 500, timeoutMillis = 2_000)
        engine = null
    }

    private fun readAsset(assets: AssetManager, path: String): ByteArray? =
        try { assets.open(path).use { it.readBytes() } } catch (_: FileNotFoundException) { null }

    companion object {
        const val HTTPS_PORT = 8443
        const val HTTP_PORT = 8080
        val VERSION: String = app.hodie.BuildConfig.VERSION_NAME
    }
}

private val BrowserKey = AttributeKey<String>("browser")

/** http://<ip>:8080/… → https://<ip>:[httpsPort]/… (endereço antigo salvo no navegador). */
internal fun Application.redirectModule(httpsPort: Int) {
    install(createApplicationPlugin("RedirectToHttps") {
        onCall { call ->
            val host = call.request.host()
            val target = "https://" + (if (host.contains(':')) "[$host]" else host) + ":$httpsPort" + call.request.uri
            call.respondRedirect(target, permanent = false)
        }
    })
}

/**
 * Rotas do painel, separadas do [WebServer] para rodar em teste na JVM (sem Android).
 * [readAsset] recebe o caminho dentro de assets (ex.: "web/index.html").
 */
internal fun Application.panelModule(
    pairing: PairingManager,
    restore: RestoreManager,
    exportFileName: () -> String,
    writeExport: suspend (OutputStream) -> Unit,
    readAsset: (String) -> ByteArray?,
    data: PanelData? = null,
    /** Painel em HTTPS: o cookie da sessão só viaja cifrado. */
    secureCookie: Boolean = false,
) {
    install(ContentNegotiation) { json() }
    install(StatusPages) {
        exception<BadInput> { call, e ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse(e.message.orEmpty()))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Pedido mal formado."))
        }
        exception<NoSuchElementException> { call, _ ->
            call.respond(HttpStatusCode.NotFound, ErrorResponse("Não encontrado."))
        }
        exception<Throwable> { call, e ->
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse(e.message ?: e::class.simpleName.orEmpty()))
        }
    }

    val requirePairing = createRouteScopedPlugin("RequirePairing") {
        onCall { call ->
            val browser = pairing.authenticate(call.request.cookies[PairingManager.COOKIE])
            if (browser == null) {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("não pareado"))
            } else {
                call.attributes.put(BrowserKey, browser.name)
            }
        }
    }

    routing {
        route("/api") {
            // ---- sem login ----
            post("/auth/pair") {
                val req = pairing.start(UserAgent.short(call.request.header(HttpHeaders.UserAgent)))
                    ?: return@post call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("muitos pedidos pendentes"))
                call.respond(PairStartResponse(req.id, req.code, req.expiresAt))
            }
            get("/auth/pair/{id}") {
                val (status, token) = pairing.poll(call.parameters["id"].orEmpty())
                if (token != null) call.response.cookies.append(sessionCookie(token, secureCookie))
                call.respond(PairPollResponse(status.name.lowercase()))
            }

            // ---- com login ----
            // Precisa ser um nó filho próprio: route("") devolve o próprio /api, e o plugin
            // instalado nele bloquearia também as rotas de pareamento acima.
            paired(requirePairing) {
                get("/status") {
                    call.respond(StatusResponse("hodie", WebServer.VERSION, call.attributes[BrowserKey]))
                }
                get("/export") {
                    call.response.header(
                        HttpHeaders.ContentDisposition,
                        "attachment; filename=\"${exportFileName()}\"",
                    )
                    call.respondOutputStream(ContentType.Application.Zip) {
                        withContext(Dispatchers.IO) { writeExport(this@respondOutputStream) }
                    }
                }
                post("/restore") {
                    val browser = call.attributes[BrowserKey]
                    val req = try {
                        restore.submit(browser) { file ->
                            withContext(Dispatchers.IO) { receiveLimited(call, file, MAX_UPLOAD_BYTES) }
                        }
                    } catch (e: InvalidBackup) {
                        return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse(e.message.orEmpty()))
                    } catch (e: IllegalStateException) {
                        return@post call.respond(HttpStatusCode.Conflict, ErrorResponse(e.message.orEmpty()))
                    }
                    call.respond(RestoreStartResponse(req.id, req.summary, req.encrypted))
                }
                get("/restore/{id}") {
                    val req = restore.poll(call.parameters["id"].orEmpty())
                        ?: return@get call.respond(RestorePollResponse("expired"))
                    call.respond(RestorePollResponse(req.status.name.lowercase(), req.error))
                }
                if (data != null) dataRoutes(data)
            }
        }

        // Painel (SPA compilada em assets/web). Rota desconhecida → index.html.
        get("/{path...}") { serveAsset(call, readAsset) }
    }
}

private const val MAX_UPLOAD_BYTES = 1_000_000_000L

private suspend fun receiveLimited(call: ApplicationCall, file: File, limit: Long) {
    call.receiveStream().use { input ->
        file.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > limit) throw InvalidBackup("O arquivo passa de ${limit / 1_000_000} MB.")
                out.write(buffer, 0, n)
            }
        }
    }
}

/** Nó transparente (não consome caminho) onde o login é exigido, como o authenticate {} do Ktor. */
private object PairedSelector : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int) =
        RouteSelectorEvaluation.Transparent
    override fun toString() = "(pareado)"
}

private fun Route.paired(plugin: RouteScopedPlugin<Unit>, build: Route.() -> Unit): Route =
    createChild(PairedSelector).apply {
        install(plugin)
        build()
    }

private suspend fun serveAsset(call: ApplicationCall, readAsset: (String) -> ByteArray?) {
    val path = call.parameters.getAll("path").orEmpty().joinToString("/")
    if (path.split('/').any { it == ".." }) return call.respond(HttpStatusCode.BadRequest)
    val requested = path.ifEmpty { "index.html" }
    val (served, bytes) = withContext(Dispatchers.IO) {
        readAsset("web/$requested")?.let { requested to it }
            ?: readAsset("web/index.html")?.let { "index.html" to it }
    } ?: return call.respond(HttpStatusCode.NotFound, "Painel não empacotado: rode `npm run build` em web/.")
    // Arquivos com hash no nome (Vite) podem ficar em cache; index.html nunca.
    call.response.header(
        HttpHeaders.CacheControl,
        if (served.startsWith("assets/")) "public, max-age=31536000, immutable" else "no-cache",
    )
    call.respondBytes(bytes, ContentType.defaultForFilePath(served))
}

private fun sessionCookie(token: String, secure: Boolean) = Cookie(
    name = PairingManager.COOKIE,
    value = token,
    httpOnly = true,
    secure = secure,
    path = "/",
    maxAge = 400 * 24 * 3600, // máximo aceito pelos navegadores; a revogação é pelo app
    extensions = mapOf("SameSite" to "Strict"),
)
