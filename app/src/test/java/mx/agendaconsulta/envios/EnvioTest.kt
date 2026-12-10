package mx.agendaconsulta.envios

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pruebas de qué citas cubre cada envío y de los límites por día. Datos inventados. */
class EnvioTest {
    private fun item(fecha: String, hora: String) = Agenda.Item("c$fecha$hora", "Paciente", "5200000000", "texto", fecha, hora)

    @Test fun envioSemanalNormalCubre7Dias() {
        assertEquals("2026-12-14" to "2026-12-20", Agenda.rangoEnvio("semana", "2026-12-14", "2026-12-13"))
    }

    @Test fun envioDiarioCubreSoloUnDia() {
        assertEquals("2026-12-14" to "2026-12-14", Agenda.rangoEnvio("manana", "2026-12-14", "2026-12-13"))
    }

    @Test fun envioPospuestoNoSeSaltaElDiaQueLeTocaba() {
        // Domingo 13 a las 9:30 pm se pospone al lunes 14 a las 8 am: debe incluir el lunes 14.
        assertEquals("2026-12-14" to "2026-12-20", Agenda.rangoEnvio("semana", "2026-12-14", "2026-12-14"))
    }

    @Test fun envioAtrasadoNoIncluyeDiasPasadosNiSeAlarga() {
        // Debió salir el domingo 13 (base lunes 14) pero salió el miércoles 16.
        assertEquals("2026-12-16" to "2026-12-20", Agenda.rangoEnvio("semana", "2026-12-14", "2026-12-16"))
    }

    @Test fun envioMuyViejoNoMandaNada() {
        val (desde, hasta) = Agenda.rangoEnvio("manana", "2026-12-01", "2026-12-10")
        assertTrue(desde > hasta) // rango vacío
    }

    @Test fun quitaCitasDeHoyQueYaPasaron() {
        val l = listOf(item("2026-12-14", "09:00"), item("2026-12-14", "18:00"), item("2026-12-15", "08:00"))
        val r = Agenda.quitarPasadas(l, "2026-12-14", 10 * 60)
        assertEquals(listOf("18:00", "08:00"), r.map { it.hora })
    }

    @Test fun minutosDeUnaHora() {
        assertEquals(16 * 60 + 30, Agenda.minutos("16:30"))
        assertEquals(9 * 60, Agenda.minutos("9:00"))
        assertEquals(0, Agenda.minutos(""))
    }

    @Test fun limiteDiarioSeReiniciaCadaDia() {
        assertEquals(12, Limites.enviados("2026-12-14", 12, "2026-12-14"))
        assertEquals(0, Limites.enviados("2026-12-13", 40, "2026-12-14"))
        assertEquals(28, Limites.quedan(40, 12))
        assertEquals(0, Limites.quedan(40, 45))
    }

    @Test fun pausaEntreMensajesDentroDelRango() {
        repeat(200) {
            val p = Limites.pausa()
            assertTrue(p in Limites.PAUSA_MIN_MS..Limites.PAUSA_MAX_MS)
        }
    }
}
