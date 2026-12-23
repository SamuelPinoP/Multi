package com.example.multi.ui.voice

import com.example.multi.ui.voice.VoiceCommandTest.Expected
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/**
 * What [parseVoiceCommand] makes of sentences said in Spanish, on the same
 * fixed day as [VoiceCommandTest]: Tuesday, December 8, 2026.
 */
@RunWith(Parameterized::class)
class SpanishVoiceCommandTest(
    private val said: String,
    private val asTarget: VoiceTarget?,
    private val expected: Expected,
) {

    @Test
    fun understandsTheSentence() {
        val command = parseVoiceCommand(said, TODAY, asTarget, SpanishVoiceWords)
        val actual = Expected(
            command.target, command.title, command.description, command.date, command.time, command.dateNote != null,
        )
        assertEquals(said, expected, actual)
    }

    companion object {
        private val TODAY: LocalDate = LocalDate.of(2026, 12, 8)
        private val EVENT = VoiceTarget.EVENT
        private val TASK = VoiceTarget.TASK
        private val NOTE = VoiceTarget.NOTE

        private fun day(month: Int, day: Int, year: Int = 2026) = LocalDate.of(year, month, day)
        private fun at(hour: Int, minute: Int = 0) = LocalTime.of(hour, minute)

        private fun case(said: String, expected: Expected, asTarget: VoiceTarget? = null) = arrayOf(said, asTarget, expected)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any?>> = listOf(
            // Qué crear, y el día dicho de muchas formas.
            case("Crea un evento el sábado 12, viaje de campamento", Expected(EVENT, "Viaje de campamento", date = day(12, 12))),
            case("Añade una tarea llamar al banco mañana", Expected(TASK, "Llamar al banco", date = day(12, 9))),
            case("Nueva tarea comprar leche hoy", Expected(TASK, "Comprar leche", date = day(12, 8))),
            case("Por favor crea una tarea regar las plantas el domingo", Expected(TASK, "Regar las plantas", date = day(12, 13))),
            case("Agrega una tarea pagar la renta para el viernes", Expected(TASK, "Pagar la renta", date = day(12, 11))),
            case("Crea un evento yoga el próximo martes", Expected(EVENT, "Yoga", date = day(12, 15))),
            case("Crea un evento viaje el martes que viene", Expected(EVENT, "Viaje", date = day(12, 15))),
            case("Crea un evento fiesta pasado mañana", Expected(EVENT, "Fiesta", date = day(12, 10))),
            case("Crea un evento cumpleaños de Ana el 1 de enero", Expected(EVENT, "Cumpleaños de Ana", date = day(1, 1, 2027))),
            case("Crea un evento boda el 12 de diciembre de 2027", Expected(EVENT, "Boda", date = day(12, 12, 2027))),
            case("Crea un evento cena de Nochevieja el treinta y uno de diciembre", Expected(EVENT, "Cena de Nochevieja", date = day(12, 31))),
            case("Crea una tarea para el 15 pagar la luz", Expected(TASK, "Pagar la luz", date = day(12, 15))),
            case("Crea un evento reunión el día 15", Expected(EVENT, "Reunión", date = day(12, 15))),
            case("Crea un evento cena el día sábado", Expected(EVENT, "Cena", date = day(12, 12))),
            // Fechas con barra: el día primero, y al revés cuando así no hay mes.
            case("Crea un evento cena con Ana el 24/12 a las 21:30", Expected(EVENT, "Cena con Ana", date = day(12, 24), time = at(21, 30))),
            case("Crea un evento comida el 12/24", Expected(EVENT, "Comida", date = day(12, 24))),
            // Horas.
            case("Crea un evento dentista el 12 de diciembre a las 5 de la tarde", Expected(EVENT, "Dentista", date = day(12, 12), time = at(17))),
            case("Programa una reunión mañana a las 10", Expected(EVENT, "Reunión", date = day(12, 9), time = at(10))),
            case("Crea un evento cena mañana por la noche a las 8", Expected(EVENT, "Cena", date = day(12, 9), time = at(20))),
            case("Crea un evento correr mañana por la mañana a las 7", Expected(EVENT, "Correr", date = day(12, 9), time = at(7))),
            case("Crea un evento gimnasio el lunes a las 7 de la mañana", Expected(EVENT, "Gimnasio", date = day(12, 14), time = at(7))),
            case("Crea un evento junta el miércoles por la tarde a las 4", Expected(EVENT, "Junta", date = day(12, 9), time = at(16))),
            case("Crea un evento cine esta noche a las 10", Expected(EVENT, "Cine", date = day(12, 8), time = at(22))),
            case("Crea un evento reunión a la una y media", Expected(EVENT, "Reunión", time = at(13, 30))),
            case("Crea un evento café a las 5 menos cuarto", Expected(EVENT, "Café", time = at(16, 45))),
            case("Crea un evento almuerzo al mediodía el jueves", Expected(EVENT, "Almuerzo", date = day(12, 10), time = at(12))),
            case("Crea un evento concierto el sábado a las 20 horas", Expected(EVENT, "Concierto", date = day(12, 12), time = at(20))),
            case("Crea un evento cena a las 9 p. m.", Expected(EVENT, "Cena", time = at(21))),
            case("Crea un evento llamada el viernes 3 de la tarde", Expected(EVENT, "Llamada", date = day(12, 11), time = at(15))),
            // Una tarea guarda solo el día, como en AI Multi; y dónde ponerla dice qué crear.
            case("Crea una tarea llamar a mamá el viernes a las 6", Expected(TASK, "Llamar a mamá", date = day(12, 11))),
            case("Añade comprar pan a mis tareas", Expected(TASK, "Comprar pan")),
            case("Pon dentista en mi calendario el viernes a las 3", Expected(EVENT, "Dentista", date = day(12, 11), time = at(15))),
            case("Añade un evento al calendario partido el sábado", Expected(EVENT, "Partido", date = day(12, 12))),
            case("Crea una tarea comprar leche por favor", Expected(TASK, "Comprar leche")),
            // Las notas guardan lo dicho como texto.
            case("Crea una nota que diga la contraseña del wifi está en el router", Expected(NOTE, "", "La contraseña del wifi está en el router")),
            case("Toma una nota lista de la compra que diga leche huevos y pan", Expected(NOTE, "Lista de la compra", "Leche huevos y pan")),
            case("Crea una nota sobre el viaje de mañana", Expected(NOTE, "", "El viaje de mañana")),
            // Un día de la semana que no coincide con el día del mes: gana el día del mes, y el editor lo dice.
            case("Crea un evento campamento el viernes 12", Expected(EVENT, "Campamento", date = day(12, 12), ambiguous = true)),
            // Lo que parece una fecha o una hora y no lo es se queda en el título.
            case("Crea un evento examen el 30 de febrero", Expected(EVENT, "Examen el 30 de febrero")),
            case("Crea una tarea comprar dos litros de leche", Expected(TASK, "Comprar dos litros de leche")),
            case("Crea una tarea revisar el informe de la mañana", Expected(TASK, "Revisar el informe de la mañana")),
            // Frases que no dicen qué crear, hasta que la persona lo elige.
            case("Tengo cita con el dentista mañana", Expected(null, "Tengo cita con el dentista mañana")),
            case("dentista mañana a las 5", Expected(EVENT, "Dentista", date = day(12, 9), time = at(17)), asTarget = EVENT),
        )
    }
}

/** Which words [voiceWordsFor] picks for the phone's language. */
class VoiceWordsForTest {

    @Test
    fun aSpanishPhone_understandsSpanish() {
        for (tag in listOf("es", "es-ES", "es-MX", "es-419", "es-US")) {
            assertSame(tag, SpanishVoiceWords, voiceWordsFor(Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun everyOtherPhone_understandsEnglish() {
        for (tag in listOf("en", "en-US", "en-GB", "fr-FR", "pt-BR", "")) {
            assertSame(tag, EnglishVoiceWords, voiceWordsFor(Locale.forLanguageTag(tag)))
        }
    }
}
