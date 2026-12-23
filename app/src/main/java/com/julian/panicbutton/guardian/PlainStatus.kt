package com.julian.panicbutton.guardian

/**
 * v1.6.0: what the family needs to know, without technical words. Pure.
 *
 * The health check keeps its technical list for the phone screen; [kindOf] turns each entry into one
 * of these kinds. [blocks] = the button cannot ask for help while it lasts. Order = importance.
 */
enum class ProblemKind(val blocks: Boolean) {
    BUTTON_MISSING(true), BLUETOOTH(true), LISTENING(true), BUTTON_SETUP(true), CONTACTS(true), PERMISSION(true),
    SIGNAL(true), PHONE_BATTERY(false), BUTTON_BATTERY(false), LOCATION(false), NOTICES(false), OTHER(false)
}

data class ButtonBattery(val name: String, val percent: Int?)

/** [person] may be empty; percentages are null when there is no recent reading. */
data class StatusFacts(
    val person: String,
    val problems: Set<ProblemKind>,
    val buttons: List<ButtonBattery>,
    val phoneBattery: Int?
)

/** SMS texts carry no accents on purpose: with them each SMS would cost about twice as much. */
object PlainStatus {
    private const val LOW_BUTTON = 20

    fun kindOf(critical: String): ProblemKind = when {
        // Fixed texts first; entries that begin with the button's own name are matched afterwards.
        critical.startsWith("batería crítica del móvil al ") -> ProblemKind.PHONE_BATTERY
        critical.startsWith("batería crítica de ") -> ProblemKind.BUTTON_BATTERY
        critical.startsWith("Bluetooth apagado") -> ProblemKind.BLUETOOTH
        critical.startsWith("las dos rutas de escucha") || critical.startsWith("faltan permisos Bluetooth") -> ProblemKind.LISTENING
        critical.startsWith("no hay ningún botón") -> ProblemKind.BUTTON_SETUP
        critical.startsWith("no hay destinatarios") -> ProblemKind.CONTACTS
        critical.startsWith("falta ubicación") || critical.startsWith("ubicación del teléfono") -> ProblemKind.LOCATION
        critical.startsWith("falta permiso") || critical.startsWith("la vigilancia real no tiene") -> ProblemKind.PERMISSION
        critical.startsWith("SIM") || critical.startsWith("sin servicio móvil") -> ProblemKind.SIGNAL
        critical.startsWith("notificaciones") || critical.startsWith("estado permanente") || critical.startsWith("avisos de problemas") -> ProblemKind.NOTICES
        critical.contains(" no detectado desde hace ") || critical.endsWith(" no ha sido detectado desde que se inició la vigilancia") -> ProblemKind.BUTTON_MISSING
        critical.contains(" anuncia un modelo no esperado") || critical.contains(" usa un paquete BLE cifrado") -> ProblemKind.BUTTON_SETUP
        else -> ProblemKind.OTHER
    }

    /** Consequences are left out: with Bluetooth off the button is always "missing", and that is one problem. */
    fun kinds(critical: List<String>): Set<ProblemKind> {
        val all = critical.filter { it.isNotBlank() }.map(::kindOf).toSortedSet()
        if (ProblemKind.BLUETOOTH in all) all -= ProblemKind.LISTENING
        if (ProblemKind.BLUETOOTH in all || ProblemKind.LISTENING in all) all -= ProblemKind.BUTTON_MISSING
        return all
    }

    private fun clean(s: String, max: Int = 30) = s.trim().replace(Regex("\\s+"), " ").take(max)
    private fun of(person: String) = clean(person).let { if (it.isEmpty()) "" else " de $it" }
    private fun call(person: String) = clean(person).let { if (it.isEmpty()) "llama por telefono" else "llama a $it" }

    private fun explain(kind: ProblemKind, f: StatusFacts): String = when (kind) {
        ProblemKind.BUTTON_MISSING -> "El movil no encuentra el boton: puede estar lejos o sin pila. Acercalo al movil y mira si se arregla."
        ProblemKind.BLUETOOTH -> "El movil tiene apagado el Bluetooth, que es lo que lo une al boton. Hay que encenderlo."
        ProblemKind.LISTENING -> "El movil no consigue escuchar al boton. Abre AlertaBLE en ese movil y sigue lo que sale en rojo."
        ProblemKind.BUTTON_SETUP -> "El boton no esta bien preparado. Abre AlertaBLE en ese movil y sigue lo que sale en rojo."
        ProblemKind.CONTACTS -> "No hay ningun telefono apuntado al que avisar. Abre AlertaBLE en ese movil y pon uno."
        ProblemKind.PERMISSION -> "A la aplicacion le falta un permiso. Abre AlertaBLE en ese movil y sigue lo que sale en rojo."
        ProblemKind.SIGNAL -> "El movil no tiene cobertura o falla su tarjeta SIM. Mira si puede hacer llamadas."
        ProblemKind.PHONE_BATTERY -> "Al movil le queda poca bateria${f.phoneBattery?.let { " ($it%)" } ?: ""} y se puede apagar. Hay que ponerlo a cargar."
        ProblemKind.BUTTON_BATTERY -> {
            val low = f.buttons.mapNotNull { it.percent }.minOrNull()
            "Al boton casi no le queda pila${low?.let { " ($it%)" } ?: ""}. Hay que cambiarla ya."
        }
        ProblemKind.LOCATION -> "El boton puede avisar, pero no diria el lugar. Hay que encender la ubicacion del movil."
        ProblemKind.NOTICES -> "El movil tiene bloqueados los avisos en pantalla. Abre AlertaBLE en ese movil y sigue lo que sale en rojo."
        ProblemKind.OTHER -> "Hay algo que revisar. Abre AlertaBLE en ese movil y sigue lo que sale en rojo."
    }

    private fun lead(f: StatusFacts): String =
        if (f.problems.any { it.blocks }) "Ahora mismo el boton${of(f.person)} NO puede pedir ayuda."
        else "Aviso sobre el boton${of(f.person)}."

    private fun batteries(f: StatusFacts, skip: Set<ProblemKind>): String {
        val parts = mutableListOf<String>()
        if (ProblemKind.BUTTON_BATTERY !in skip) f.buttons.forEach { b ->
            val which = if (f.buttons.size == 1) "del boton" else "de ${clean(b.name, 20)}"
            parts += when {
                b.percent == null -> "Pila $which: sin dato ahora."
                b.percent <= LOW_BUTTON -> "Pila $which: ${b.percent}%, queda poca. Hay que cambiarla pronto."
                else -> "Pila $which: ${b.percent}%."
            }
        }
        if (ProblemKind.PHONE_BATTERY !in skip && f.phoneBattery != null) parts += "Bateria del movil: ${f.phoneBattery}%."
        return parts.joinToString(" ")
    }

    /** At most two explanations: more would not be read. */
    private fun problems(f: StatusFacts): String = f.problems.sorted().take(2).joinToString(" ") { explain(it, f) }

    /** Daily or weekly message. */
    fun status(f: StatusFacts): String =
        if (f.problems.isEmpty()) "Hola. El boton${of(f.person)} funciona bien. ${batteries(f, emptySet())}".trim()
        else "Hola. ${lead(f)} ${problems(f)} ${batteries(f, f.problems)}".trim()

    fun problem(f: StatusFacts): String = "${lead(f)} ${problems(f)}"
    fun reminder(f: StatusFacts): String = "Sigue sin arreglarse. ${problem(f)}"
    fun resolved(person: String): String = "Ya esta arreglado: el boton${of(person)} vuelve a funcionar bien."

    fun disarmed(person: String, time: String, scheduled: Boolean): String =
        "Alguien ha apagado la vigilancia del boton${of(person)} a las $time. Ahora el boton NO pide ayuda." +
            if (scheduled) " No te llegaran mas mensajes hasta que se encienda." else ""

    fun rearmed(person: String, time: String): String =
        "La vigilancia del boton${of(person)} esta encendida otra vez desde las $time."

    /** Told once when the periodic message is set up: its absence is the only sign of a switched-off phone. */
    fun intro(person: String, plan: StatusPlan): String =
        "Hola. ${plan.every().replaceFirstChar { it.uppercase() }} sobre las ${plan.time()} te llegara un SMS para decirte si funciona el boton${of(person)}. " +
            "Si algun dia no te llega, ${call(person)}: el movil puede estar apagado."

    fun goodbye(person: String): String =
        "Ya no te llegaran los mensajes que dicen si funciona el boton${of(person)}. Es un cambio hecho a proposito."
}
