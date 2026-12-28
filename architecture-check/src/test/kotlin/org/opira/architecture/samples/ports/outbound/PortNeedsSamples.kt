package org.opira.architecture.samples.ports.outbound

// Sample ports, and functions that receive them. PortNeedsTest checks which of these functions it reports, so the rule
// on the domain modules is known to find each kind of surplus.

fun interface ReadPort { fun read(id: String): String }
fun interface WritePort { fun write(id: String) }
fun interface RemovePort { fun remove(id: String) }
fun interface SavePort { operator fun invoke(id: String) }
fun interface OpenPort { operator fun invoke(block: (String) -> Unit) }

interface FindPort {
    fun byId(id: String): String
    fun byName(name: String): String
}

interface InheritingGroup : ReadPort, WritePort

interface HoldingGroup {
    val reader: ReadPort
    val save: SavePort
}

// Reported

context(reader: ReadPort, _: WritePort)
fun declaresAPortItNeverUses(id: String) = reader.read(id)

context(ports: InheritingGroup)
fun usesPartOfAnInheritingGroup(id: String) = ports.write(id)

context(ports: HoldingGroup)
fun usesPartOfAHoldingGroup(id: String) = ports.save(id)

context(finder: FindPort)
fun usesOneFunctionOfTwo(id: String) = finder.byId(id)

context(reader: ReadPort, remover: RemovePort)
fun passesOnOnlyOnePort(id: String) = needsItTwoCallsBelow(id, reader = reader) + remover.hashCode()

context(_: RemovePort, _: ReadPort)
fun passesOnOneOfTwoUnnamedPorts(id: String) = needsItTwoCallsBelow(id)

fun receivesAnOptionalPortItNeverUses(id: String, reader: ReadPort, @Suppress("UnusedParameter") writer: WritePort?) = reader.read(id)

class ReceivesAPortItNeverUses(private val reader: ReadPort, @Suppress("unused") private val writer: WritePort) {
    fun read(id: String) = reader.read(id)
}

// Not reported

context(reader: ReadPort)
fun needsItTwoCallsBelow(id: String): String = passesItOn(id)

context(reader: ReadPort)
private fun passesItOn(id: String): String = id.readWithIt()

context(reader: ReadPort)
private fun String.readWithIt(): String = reader.read(this)

context(ports: InheritingGroup)
fun usesAllOfAnInheritingGroup(id: String) = ports.write(ports.read(id))

context(ports: HoldingGroup)
fun usesAllOfAHoldingGroup(id: String) = ports.save(ports.reader.read(id))

context(finder: FindPort)
fun usesBothFunctions(id: String) = finder.byName(finder.byId(id))

context(open: OpenPort, save: SavePort)
fun callsPortsWithoutNamingAFunction() = open { save(it) }

context(reader: ReadPort)
fun refersToThePort(ids: List<String>) = ids.map(reader::read)

context(reader: ReadPort)
fun callsAMemberThatNeedsThePort(id: String) = Holder().readIt(id)

private class Holder {
    context(reader: ReadPort)
    fun readIt(id: String) = reader.read(id)
}
