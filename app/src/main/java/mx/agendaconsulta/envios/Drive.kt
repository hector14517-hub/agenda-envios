package mx.agendaconsulta.envios

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class NecesitaPermiso : Exception("Abre Agenda Envíos y toca «Conectar con Google».")

/** Lee y guarda la agenda en la carpeta privada de Google Drive (la misma que usa el programa de PC). */
object Drive {
    private const val FILES = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    private val lock = Any()

    fun solicitud(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.appdata"), Scope("email")))
        .build()

    /** No llamar desde el hilo principal. */
    fun token(ctx: Context): String {
        val r = Tasks.await(Identity.getAuthorizationClient(ctx).authorize(solicitud()), 40, TimeUnit.SECONDS)
        if (r.hasResolution()) throw NecesitaPermiso()
        return r.accessToken ?: throw NecesitaPermiso()
    }

    private fun http(metodo: String, url: String, tok: String, cuerpo: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 30000
        c.setRequestProperty("Authorization", "Bearer $tok")
        if (metodo == "PATCH") { c.requestMethod = "POST"; c.setRequestProperty("X-HTTP-Method-Override", "PATCH") }
        else c.requestMethod = metodo
        if (cuerpo != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            c.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code == 401) throw NecesitaPermiso()
        if (code !in 200..299) {
            val m = try { JSONObject(txt).getJSONObject("error").optString("message") } catch (e: Exception) { "" }
            throw Exception("Google respondió $code ${m.take(120)}")
        }
        return txt
    }

    fun correo(tok: String): String =
        JSONObject(http("GET", "https://www.googleapis.com/oauth2/v3/userinfo", tok)).optString("email", "")

    private fun buscarId(tok: String): String? {
        val q = URLEncoder.encode("name='agenda.json'", "UTF-8")
        val j = JSONObject(http("GET", "$FILES?spaces=appDataFolder&q=$q&fields=files(id)", tok))
        val a = j.optJSONArray("files") ?: return null
        return if (a.length() > 0) a.getJSONObject(0).optString("id") else null
    }

    class SinAgenda : Exception("No encontré tu agenda en Google Drive. En tu computadora entra a ⚙️ Configuración → «Conectar con Google» con esta misma cuenta.")

    fun leer(ctx: Context): JSONObject {
        val tok = token(ctx)
        val id = buscarId(tok) ?: throw SinAgenda()
        return JSONObject(http("GET", "$FILES/$id?alt=media", tok))
    }

    /** Descarga, aplica el cambio y vuelve a subir solo si hubo cambios. */
    fun modificar(ctx: Context, cambio: (JSONObject) -> Boolean): JSONObject = synchronized(lock) {
        val tok = token(ctx)
        val id = buscarId(tok) ?: throw SinAgenda()
        val d = JSONObject(http("GET", "$FILES/$id?alt=media", tok))
        if (cambio(d)) http("PATCH", "$UPLOAD/$id?uploadType=media", tok, d.toString())
        d
    }
}
