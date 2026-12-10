package mx.agendaconsulta.envios

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pruebas de la lógica de la agenda. Todos los datos son inventados. */
class AgendaTest {

    // ---------- respuestas SÍ / NO ----------
    @Test fun respuestasQueConfirman() {
        for (t in listOf("Sí", "si", "SI!", "Síí", "Claro", "confirmo", "Ok", "de acuerdo", "Perfecto, gracias", "Ahí estaré", "👍", "¡Sí!"))
            assertEquals("«$t»", "Confirmada", Agenda.clasificar(t))
    }

    @Test fun respuestasQuePidenCambio() {
        for (t in listOf("No", "no puedo", "NO.", "Nop", "No, una disculpa"))
            assertEquals("«$t»", "Reagendar", Agenda.clasificar(t))
    }

    @Test fun respuestasEnMayusculasConAcento() {
        assertEquals("Confirmada", Agenda.clasificar("SÍ"))
        assertEquals("Reagendar", Agenda.clasificar("NO"))
    }

    @Test fun respuestasConSaludoOAgradecimiento() {
        for (t in listOf("Buenas tardes, sí", "Hola! Sí, gracias", "Buen día. Confirmo", "Gracias, ahí estaré",
                "Muchas gracias, sí asistiré", "Hola buenas noches, sí", "Bueno sí"))
            assertEquals("«$t»", "Confirmada", Agenda.clasificar(t))
        for (t in listOf("Buenas tardes, no voy a poder", "Hola, no puedo esta semana", "Gracias, no"))
            assertEquals("«$t»", "Reagendar", Agenda.clasificar(t))
        for (t in listOf("Va", "Va!", "Buenas tardes, va", "Va, gracias", "Va 👍", "Hola, va, ahí estaré"))
            assertEquals("«$t»", "Confirmada", Agenda.clasificar(t))
        for (t in listOf("Hola", "Buenas tardes", "Gracias", "Bueno, no sé", "Hola, ¿me puede llamar?", "Hola, va a ser en línea?", "Va a llegar mi mamá"))
            assertNull("«$t»", Agenda.clasificar(t))
    }

    @Test fun respuestasQueNoSeAdivinan() {
        for (t in listOf("No sé todavía", "No hay problema", "no te preocupes", "Hola, ¿a qué hora era?", "Silvia te manda saludos", "Oka, luego le digo"))
            assertNull("«$t»", Agenda.clasificar(t))
    }

    // ---------- teléfonos ----------
    private fun agenda(pais: String? = null) = JSONObject().apply {
        put("ajustes", JSONObject().apply { if (pais != null) put("pais", pais) })
        put("pacientes", JSONArray()); put("citas", JSONArray())
    }

    @Test fun telefonoDe10DigitosLlevaLada52() {
        assertEquals("525500000000", Agenda.telWA(agenda(), "55 0000 0000"))
        assertEquals("525500000000", Agenda.telWA(agenda(), "(55) 0000-0000"))
    }

    @Test fun formasAntiguasDeCelularEnMexico() {
        assertEquals("525500000000", Agenda.telWA(agenda(), "044 55 0000 0000"))
        assertEquals("525500000000", Agenda.telWA(agenda(), "045 55 0000 0000"))
        // Un número de Estados Unidos/Canadá guardado con +1 no se cambia a México.
        assertEquals("12145550000", Agenda.telWA(agenda(), "+1 214 555 0000"))
        assertEquals("525500000000", Agenda.telWA(agenda(), "+52 1 55 0000 0000"))
        // En otro país no se tocan.
        assertEquals("15550000000", Agenda.telWA(agenda("1"), "1 555 000 0000"))
    }

    @Test fun telefonoConLadaSeRespeta() {
        assertEquals("525500000000", Agenda.telWA(agenda(), "+52 55 0000 0000"))
        assertEquals("15550000000", Agenda.telWA(agenda("1"), "555 000 0000"))
        assertEquals("", Agenda.telWA(agenda(), "sin teléfono"))
    }

    // ---------- horas y fechas ----------
    @Test fun horaEnFormato12h() {
        assertEquals("4:00 pm", Agenda.horaTxt("16:00"))
        assertEquals("12:30 pm", Agenda.horaTxt("12:30"))
        assertEquals("12:00 am", Agenda.horaTxt("00:00"))
        assertEquals("9:05 am", Agenda.horaTxt("09:05"))
    }

    @Test fun sumarDiasCruzaMesYAnio() {
        assertEquals("2027-01-02", Agenda.addD("2026-12-30", 3))
        assertEquals(7L, Agenda.diffDias("2026-12-01", "2026-12-08"))
    }

    // ---------- mensaje ----------
    private fun paciente(id: String, nombre: String, extra: JSONObject.() -> Unit = {}) = JSONObject().apply {
        put("id", id); put("nombre", nombre); put("tel1", "5500000000"); extra()
    }

    @Test fun mensajeConPlantillaPropia() {
        val d = agenda()
        Agenda.ajustes(d).put("plantilla", "Hola {nombre}: cita {lugar} el {fecha} a las {hora}. {desconocida}")
        val p = paciente("p1", "ana maría prueba") { put("modalidad", "linea") }
        val c = JSONObject().apply { put("fecha", "2026-12-14"); put("hora", "17:00") }
        assertEquals("Hola Ana: cita en línea el lunes 14 de diciembre a las 5:00 pm. {desconocida}", Agenda.mensaje(d, c, p))
    }

    @Test fun saludoPersonalizadoSinRepetirHola() {
        val d = agenda()
        Agenda.ajustes(d).put("plantilla", "Hola, {nombre}.")
        val p = paciente("p1", "Juan Prueba") { put("saludo", "Hola Juanito") }
        val c = JSONObject().apply { put("fecha", "2026-12-14"); put("hora", "17:00") }
        assertEquals("Hola, Juanito.", Agenda.mensaje(d, c, p))
    }

    // ---------- citas fijas ----------
    @Test fun generaCitasSemanalesSinDuplicar() {
        val d = agenda()
        Agenda.arr(d, "pacientes").put(paciente("p1", "Paciente Uno") {
            put("frecuencia", "semanal"); put("inicio", "2026-12-07"); put("hora", "16:00") })
        assertEquals(2, Agenda.generar(d, "2026-12-07", "2026-12-20"))
        assertEquals(0, Agenda.generar(d, "2026-12-07", "2026-12-20")) // la segunda vez no repite
        assertEquals(listOf("2026-12-07", "2026-12-14"), Agenda.citas(d).map { Agenda.str(it, "fecha") })
    }

    @Test fun respetaCitasOmitidasYPacientesInactivos() {
        val d = agenda()
        Agenda.arr(d, "pacientes").put(paciente("p1", "Paciente Uno") {
            put("frecuencia", "semanal"); put("inicio", "2026-12-07"); put("hora", "16:00") })
        Agenda.arr(d, "pacientes").put(paciente("p2", "Paciente Dos") {
            put("frecuencia", "semanal"); put("inicio", "2026-12-07"); put("hora", "17:00"); put("activo", false) })
        Agenda.arr(d, "omitidas").put("p1|2026-12-14")
        assertEquals(1, Agenda.generar(d, "2026-12-07", "2026-12-20"))
    }

    @Test fun pendientesExcluyeEnviadas() {
        val d = agenda()
        Agenda.arr(d, "pacientes").put(paciente("p1", "Paciente Uno") {
            put("frecuencia", "semanal"); put("inicio", "2026-12-07"); put("hora", "16:00") })
        Agenda.generar(d, "2026-12-07", "2026-12-20")
        val antes = Agenda.pendientes(d, "2026-12-07", "2026-12-20")
        assertEquals(2, antes.size)
        Agenda.marcarEnviadas(d, listOf(antes[0].citaId))
        val despues = Agenda.pendientes(d, "2026-12-07", "2026-12-20")
        assertEquals(1, despues.size)
        assertTrue(despues[0].fecha == "2026-12-14")
    }

    // ---------- ¿a qué cita responde? ----------
    private fun agendaConCitas(): JSONObject {
        val d = agenda()
        val manana = Agenda.addD(Agenda.hoy(), 1)
        Agenda.arr(d, "pacientes").put(paciente("p1", "Laura Ejemplo Prueba") { put("tel1", "55 1111 0000") })
        Agenda.arr(d, "pacientes").put(paciente("p2", "Pedro Inventado") { put("tel1", "55 2222 0000") })
        Agenda.arr(d, "pacientes").put(paciente("p3", "Pedro Ficticio") { put("tel1", "55 3333 0000") })
        for ((cid, pid, enviado) in listOf(Triple("c1", "p1", true), Triple("c2", "p2", true), Triple("c3", "p3", true)))
            Agenda.arr(d, "citas").put(JSONObject().apply {
                put("id", cid); put("pid", pid); put("fecha", manana); put("hora", "16:00"); put("estado", "Pendiente")
                put("enviado", if (enviado) "2026-01-01T10:00:00" else JSONObject.NULL)
            })
        return d
    }

    @Test fun identificaPorNombreDelContacto() {
        val d = agendaConCitas()
        assertEquals("c1", Agenda.str(Agenda.identificar(d, "Laura Ejemplo")!!, "id"))
        assertEquals("c1", Agenda.str(Agenda.identificar(d, "Laura (2 mensajes)")!!, "id"))
    }

    @Test fun identificaPorNumeroSiNoEstaGuardado() {
        val d = agendaConCitas()
        assertEquals("c2", Agenda.str(Agenda.identificar(d, "+52 1 55 2222 0000")!!, "id"))
    }

    @Test fun noAdivinaSiHayDosPacientesConElMismoNombre() {
        assertNull(Agenda.identificar(agendaConCitas(), "Pedro"))
    }

    @Test fun ignoraCitasALasQueNoSeLesMandoRecordatorio() {
        val d = agendaConCitas()
        Agenda.citas(d).first { Agenda.str(it, "id") == "c1" }.put("enviado", JSONObject.NULL)
        assertNull(Agenda.identificar(d, "Laura"))
    }

    @Test fun contactosQueNoSonPacientesNoSonCandidatos() {
        val d = agendaConCitas()
        assertTrue(Agenda.candidatos(d, "Mamá").isEmpty())
        assertTrue(Agenda.candidatos(d, "+52 55 9999 0000").isEmpty())
        assertEquals(setOf("p2", "p3"), Agenda.candidatos(d, "Pedro"))
    }
}
