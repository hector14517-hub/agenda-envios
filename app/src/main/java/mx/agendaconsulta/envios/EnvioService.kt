package mx.agendaconsulta.envios

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Abre WhatsApp con cada recordatorio ya escrito y oprime «Enviar». */
class EnvioService : AccessibilityService() {
    companion object {
        @Volatile var inst: EnvioService? = null
        @Volatile var ocupado = false
        private val WA = setOf("com.whatsapp", "com.whatsapp.w4b")
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var esperando = false
    @Volatile private var listo = false
    private var pendiente: Pair<String, String>? = null // (alcance, desde) que espera al desbloqueo
    @Volatile private var enCola: Triple<String, String, String?>? = null // envío que llegó mientras otro estaba en curso
    private var desbloqueo: BroadcastReceiver? = null

    override fun onServiceConnected() {
        inst = this; Util.log(this, "Permiso «Enviar mensajes» activo")
        // Si un envío programado no salió por falta de este permiso, se hace ahora.
        val p = Util.prefs(this)
        p.getString("pendientePermiso", null)?.let { a ->
            val desde = p.getString("pendientePermisoDesde", null)
            p.edit().remove("pendientePermiso").remove("pendientePermisoDesde").apply()
            main.postDelayed({ ronda(a, "al activar el permiso", desde) }, 3000)
        }
    }
    override fun onDestroy() { inst = null; quitarEspera(); super.onDestroy() }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (esperando && WA.contains(e?.packageName?.toString() ?: "")) intentarEnviar()
    }

    private fun buscarBoton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (pkg in WA) root.findAccessibilityNodeInfosByViewId("$pkg:id/send")?.firstOrNull { it.isVisibleToUser }?.let { return it }
        for (t in listOf("Enviar", "Send")) root.findAccessibilityNodeInfosByText(t)?.firstOrNull {
            it.isVisibleToUser && (it.contentDescription?.toString().equals(t, true))
        }?.let { return it }
        return null
    }

    private fun intentarEnviar() {
        if (!esperando) return
        val root = rootInActiveWindow ?: return
        if (!WA.contains(root.packageName?.toString() ?: "")) return
        var n = buscarBoton(root) ?: return
        while (!n.isClickable && n.parent != null) n = n.parent
        if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { esperando = false; listo = true }
    }

    /** espera: cuánto esperar a que aparezca el botón «Enviar» (más la primera vez: WhatsApp puede tardar en abrir). */
    private fun enviarUno(pkg: String, it: Agenda.Item, espera: Long = 20_000L): Boolean {
        listo = false; esperando = true
        val uri = Uri.parse("whatsapp://send?phone=" + it.tel + "&text=" + Uri.encode(it.texto))
        main.post {
            try { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
            catch (e: Exception) { esperando = false }
        }
        val t0 = System.currentTimeMillis()
        while (esperando && System.currentTimeMillis() - t0 < espera) { Thread.sleep(500); main.post { intentarEnviar() } }
        esperando = false
        if (!listo) main.post { performGlobalAction(GLOBAL_ACTION_BACK) } // cierra avisos de WhatsApp (p. ej. número sin WhatsApp)
        return listo
    }

    private fun quitarEspera() { desbloqueo?.let { try { unregisterReceiver(it) } catch (e: Exception) {} }; desbloqueo = null }

    private fun esperarDesbloqueo(alcance0: String, desde0: String, n: Int) {
        // Si ya había otro envío esperando, se combinan: gana el semanal y el día más temprano.
        var alcance = alcance0; var desde = desde0
        pendiente?.let { (a, d) -> if (a == "semana") alcance = "semana"; if (d < desde) desde = d }
        pendiente = alcance to desde
        Util.avisar(this, "Tienes $n recordatorios listos", "Desbloquea tu teléfono y se enviarán solos.", 2)
        Util.log(this, "Esperando a que desbloquees el teléfono para enviar $n recordatorios")
        if (desbloqueo == null) {
            desbloqueo = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val a = pendiente ?: return
                    pendiente = null; quitarEspera()
                    main.postDelayed({ ronda(a.first, "al desbloquear", a.second) }, 1500)
                }
            }
            val f = IntentFilter(Intent.ACTION_USER_PRESENT)
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(desbloqueo, f, Context.RECEIVER_EXPORTED)
            else registerReceiver(desbloqueo, f)
        }
    }

    private val candado = Any()

    /** Termina un envío y, si llegó otro mientras tanto, lo inicia. */
    private fun liberar() {
        val c = synchronized(candado) { ocupado = false; enCola.also { enCola = null } }
        if (c != null) main.postDelayed({ ronda(c.first, c.second, c.third) }, 3000)
    }

    /**
     * Manda un solo mensaje de prueba al número del propio psicólogo, para comprobar que todo
     * funciona sin molestar a ningún paciente. No cuenta para el límite diario ni toca la agenda.
     * Devuelve false si ya hay un envío en curso.
     */
    fun prueba(tel: String): Boolean {
        synchronized(candado) { if (ocupado) return false; ocupado = true }
        Thread {
            try {
                val pkg = Util.paqueteWA(this) ?: throw Exception("No encontré WhatsApp en este teléfono")
                val texto = "✅ Mensaje de prueba de Agenda Envíos. Si te llegó, los recordatorios a tus pacientes funcionarán igual."
                val ok = enviarUno(pkg, Agenda.Item("prueba", "Prueba", tel, texto, Agenda.hoy(), "00:00"), 35_000L)
                main.post { performGlobalAction(GLOBAL_ACTION_HOME) }
                Util.log(this, if (ok) "Mensaje de prueba enviado" else "No se pudo enviar el mensaje de prueba")
                Util.avisar(this, if (ok) "¡Funciona! Mensaje de prueba enviado" else "No se pudo enviar el mensaje de prueba",
                    if (ok) "Revisa tu chat contigo mismo en WhatsApp. La app está lista para mandar recordatorios."
                    else "Revisa que el número sea el tuyo (10 dígitos), que WhatsApp funcione y que el paso 3 «Enviar mensajes» esté activo.")
            } catch (e: Exception) {
                Util.log(this, "Error en la prueba: " + (e.message ?: e.toString()))
                Util.avisar(this, "No se pudo enviar el mensaje de prueba", e.message ?: "Error desconocido")
            } finally { liberar() }
        }.start()
        return true
    }

    /**
     * alcance: "semana" (7 días) o "manana" (1 día).
     * desdeOrig: primer día de citas a recordar cuando el envío es atrasado o pospuesto,
     * para no saltarse las citas que le tocaban; si es null, se usa «mañana».
     */
    fun ronda(alcance: String, origen: String, desdeOrig: String? = null) {
        val hoy = Agenda.hoy()
        // base: día de inicio original (se conserva al posponer); el fin del rango se calcula con él.
        val base = desdeOrig ?: Util.rango(alcance).first
        // Nunca antes de hoy: no se mandan recordatorios de citas que ya pasaron.
        val (desde, hasta) = Agenda.rangoEnvio(alcance, base, hoy)
        // Nada de mensajes automáticos de madrugada (p. ej. si el teléfono se encendió o
        // desbloqueó a las 3 am): se deja para las 8:00 am. El envío manual sí se respeta.
        if (origen != "manual" && !Programador.horaPermitida()) {
            Programador.posponer(this, alcance, base)
            Util.log(this, "Fuera de horario ($origen): los recordatorios se mandarán a las ${Programador.HORA_INICIO}:00 am")
            return
        }
        synchronized(candado) {
            if (ocupado) {
                // No se pierde: se hace al terminar el envío en curso (el semanal incluye al diario).
                val c = enCola
                if (c == null || (c.first == "manana" && alcance == "semana")) enCola = Triple(alcance, origen, base)
                Util.log(this, "Hay un envío en curso; el siguiente ($origen) se hará al terminar")
                return
            }
            ocupado = true
        }
        Thread {
            val pm = getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "agenda:envio")
            try {
                var lista = emptyList<Agenda.Item>()
                var errLic: String? = null
                val sinAnotar = EnviadosLocal.todos(this)
                Drive.modificar(this) { d ->
                    // Primero se anotan los que ya se enviaron en una vuelta anterior pero no se guardaron.
                    if (sinAnotar.isNotEmpty()) Agenda.marcarEnviadas(d, sinAnotar)
                    errLic = Agenda.licencia(d)
                    val n = if (errLic == null) Agenda.generar(d, desde, hasta) else 0
                    lista = Agenda.pendientes(d, desde, hasta)
                    n > 0 || sinAnotar.isNotEmpty()
                }
                EnviadosLocal.quitar(this, sinAnotar)
                errLic?.let { throw Exception(it) }
                // Citas de hoy cuya hora ya pasó: ya no tiene caso recordarlas.
                val ahora = java.util.Calendar.getInstance()
                val minAhora = ahora.get(java.util.Calendar.HOUR_OF_DAY) * 60 + ahora.get(java.util.Calendar.MINUTE)
                lista = Agenda.quitarPasadas(lista, hoy, minAhora)
                if (lista.isEmpty()) { Util.log(this, "Sin recordatorios pendientes ($origen)"); return@Thread }
                val pkg = Util.paqueteWA(this) ?: throw Exception("No encontré WhatsApp en este teléfono")
                val quedanHoy = Limites.quedanHoy(this)
                if (quedanHoy <= 0) {
                    Util.log(this, "Límite diario alcanzado (${Limites.maxDia(this)}); faltan ${lista.size} para otro día")
                    Util.avisar(this, "Hoy ya se mandó el máximo de recordatorios",
                        "Para cuidar tu número de WhatsApp se mandan como máximo ${Limites.maxDia(this)} al día. Faltan ${lista.size}: mañana toca «Mandar ahora» o activa el envío diario.")
                    return@Thread
                }
                val tanda = lista.take(quedanHoy)
                // Tiempo suficiente para la tanda completa (pausas + espera de WhatsApp) más un margen.
                wl.acquire(tanda.size * (Limites.PAUSA_MAX_MS + 25000L) + 2 * 60 * 1000L)
                Thread.sleep(800)
                if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                    main.post { esperarDesbloqueo(alcance, base, tanda.size) }
                    return@Thread
                }
                val ok = mutableListOf<String>(); val fallas = mutableListOf<String>()
                var fallasSeguidas = 0; var detenido = false; var bloqueado = false; var fueraHorario = false
                val kg = getSystemService(KeyguardManager::class.java)
                for ((i, it) in tanda.withIndex()) {
                    // Si el teléfono se bloqueó a media tanda, se pausa y sigue al desbloquear.
                    if (kg.isKeyguardLocked) { bloqueado = true; break }
                    // Si la tanda se alarga más allá de las 9 pm, el resto se deja para las 8 am.
                    if (origen != "manual" && !Programador.horaPermitida()) { fueraHorario = true; break }
                    if (enviarUno(pkg, it, if (i == 0) 35_000L else 20_000L)) {
                        ok += it.citaId; fallasSeguidas = 0; Limites.contar(this)
                        EnviadosLocal.agregar(this, it.citaId) // por si luego falla el internet
                        Util.log(this, "Enviado: ${it.nombre} (${it.fecha} ${it.hora})")
                    } else if (kg.isKeyguardLocked) {
                        bloqueado = true; break // no fue culpa del número: se bloqueó la pantalla
                    } else {
                        fallas += it.nombre; fallasSeguidas++
                        Util.log(this, "No se pudo enviar: ${it.nombre}")
                        if (fallasSeguidas >= Limites.MAX_FALLAS_SEGUIDAS) { detenido = true; break }
                    }
                    if (i < tanda.size - 1) Thread.sleep(Limites.pausa())
                }
                main.post { performGlobalAction(GLOBAL_ACTION_HOME) }
                var sinGuardar = false
                if (ok.isNotEmpty()) try {
                    Drive.modificar(this) { d -> Agenda.marcarEnviadas(d, ok); true }
                    EnviadosLocal.quitar(this, ok)
                } catch (e: Exception) {
                    // Los mensajes sí salieron; solo falta anotarlos. Quedan guardados en el teléfono
                    // y se anotan en la siguiente vuelta, sin volver a mandarlos.
                    sinGuardar = true
                    Util.log(this, "Enviados, pero no pude anotarlos en tu agenda (" + (e.message ?: "sin internet") + "). Se anotarán después.")
                }
                if (bloqueado) {
                    val resto = tanda.size - ok.size - fallas.size
                    Util.log(this, "Se bloqueó el teléfono a medio envío: ${ok.size} enviados, faltan $resto")
                    main.post { esperarDesbloqueo(alcance, base, resto) }
                    return@Thread
                }
                if (fueraHorario) {
                    Programador.posponer(this, alcance, base)
                    Util.log(this, "Se llegó a las 9 pm a medio envío: ${ok.size} enviados; el resto sale a las ${Programador.HORA_INICIO}:00 am")
                }
                val faltan = lista.size - ok.size - fallas.size
                val partes = mutableListOf<String>()
                partes += if (fallas.isEmpty()) "Las respuestas SÍ/NO se anotarán solas en tu agenda."
                    else "No se pudo enviar a: " + fallas.joinToString(", ") + ". Revisa sus números."
                if (detenido) partes += "Me detuve después de ${Limites.MAX_FALLAS_SEGUIDAS} fallas seguidas para no forzar WhatsApp. Abre WhatsApp, revisa que funcione y vuelve a intentar con «Mandar ahora»."
                if (fueraHorario) partes += "Quedaron $faltan sin mandar porque dieron las 9 pm; se mandarán solos mañana a las ${Programador.HORA_INICIO}:00 am."
                else if (faltan > 0) partes += "Quedaron $faltan sin mandar" + (if (!detenido) " porque se llegó al máximo de ${Limites.maxDia(this)} por día" else "") + ". Mañana toca «Mandar ahora» o activa el envío diario."
                if (sinGuardar) partes += "Aún no se anotaron como enviados en tu agenda (falló el internet); se anotarán solos después."
                if (detenido) Util.log(this, "Envío detenido tras ${Limites.MAX_FALLAS_SEGUIDAS} fallas seguidas")
                Util.avisar(this, "Recordatorios enviados: ${ok.size} de ${lista.size}", partes.joinToString(" "))
            } catch (e: Exception) {
                Util.log(this, "Error: " + (e.message ?: e.toString()))
                Util.avisar(this, "No se enviaron tus recordatorios", e.message ?: "Error desconocido")
            } finally {
                if (wl.isHeld) wl.release()
                liberar()
            }
        }.start()
    }
}
