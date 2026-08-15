package dev.slne.nexo.furnitureplacer

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.nexomc.nexo.api.NexoFurniture
import com.nexomc.nexo.api.NexoItems
import com.nexomc.nexo.mechanics.furniture.FurnitureMechanic
import com.nexomc.nexo.mechanics.furniture.IFurniturePacketManager
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f

class NexoFurniturePlacer : JavaPlugin() {

    override fun onLoad() {
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { registrar ->
            registrar.registrar().register(createCommand())
        }
    }

    private fun createCommand() = Commands.literal("nexoexport")
        .then(
            Commands.argument("radius", DoubleArgumentType.doubleArg(0.0))
                .executes { ctx ->
                    exportAround(
                        ctx.source.playerOrThrow,
                        DoubleArgumentType.getDouble(ctx, "radius")
                    )
                    Command.SINGLE_SUCCESS
                }
        )
        .build()


    private fun exportAround(player: Player, radius: Double) {
        val world = player.world
        val center = player.location

        val displays = world.getNearbyEntitiesByType(
            ItemDisplay::class.java,
            center,
            radius,
            radius,
            radius
        ).filter { display ->
            runCatching {
                NexoFurniture.isFurniture(display)
            }.getOrDefault(false)
        }

        player.sendMessage(
            "Found ${displays.size} Nexo furniture displays within $radius blocks."
        )

        var exported = 0
        var failed = 0

        displays.forEach { display ->
            try {
                if (exportFurniture(display)) {
                    exported++
                } else {
                    failed++
                }
            } catch (throwable: Throwable) {
                failed++

                logger.severe(
                    "Failed to export furniture ${display.uniqueId} " +
                            "at ${display.location}: ${throwable.message}"
                )

                throwable.printStackTrace()
            }
        }

        world.save()

        player.sendMessage(
            "Export finished: $exported exported, $failed failed."
        )
    }

    private fun exportFurniture(display: ItemDisplay): Boolean {
        val mechanic = NexoFurniture.furnitureMechanic(display)

        if (mechanic == null) {
            logger.warning(
                "No FurnitureMechanic found for ${display.uniqueId}"
            )

            return false
        }

        val furnitureId = mechanic.itemID

        logger.info(
            "Exporting furniture '$furnitureId' " +
                    "(${display.uniqueId}) at ${formatLocation(display)}"
        )

        val packetFurniture = IFurniturePacketManager.furnitureBaseMap[display.uniqueId]
        val packetItem = packetFurniture?.itemStack
        val configuredItem = runCatching {
            NexoItems.itemFromId(furnitureId)?.build()
        }.onFailure {
            logger.warning(
                "Could not build configured Nexo item '$furnitureId': " +
                        "${it.message}"
            )
        }.getOrNull()

        val itemToMaterialize = when {
            packetItem != null && !packetItem.type.isAir -> {
                logger.info(
                    "Using packet FurnitureBaseEntity item for '$furnitureId'"
                )

                packetItem.clone()
            }

            configuredItem != null && !configuredItem.type.isAir -> {
                logger.warning(
                    "Packet item missing for '$furnitureId'. " +
                            "Using configured Nexo item."
                )

                configuredItem.clone()
            }

            else -> {
                logger.severe(
                    "Could not resolve ItemStack for '$furnitureId'"
                )

                return false
            }
        }

        display.setItemStack(itemToMaterialize)
        materializeDisplayProperties(
            display = display,
            mechanic = mechanic
        )
        display.isPersistent = true

        if (display.itemStack.type.isAir) {
            logger.severe(
                "Furniture '$furnitureId' became AIR after materialization."
            )

            return false
        }

        return true
    }

    private fun materializeDisplayProperties(
        display: ItemDisplay,
        mechanic: FurnitureMechanic
    ) {
        val props = mechanic.properties
        display.itemDisplayTransform = props.displayTransform
        props.trackingRotation?.let { display.billboard = it }
        props.viewRange?.let { display.viewRange = it }
        props.shadowStrength?.let { display.shadowStrength = it }
        props.shadowRadius?.let { display.shadowRadius = it }
        display.displayWidth = props.displayWidth
        display.displayHeight = props.displayHeight
        display.brightness = props.brightness
        display.glowColorOverride = props.glowColor
        display.transformation = Transformation(
            Vector3f(props.translation),
            Quaternionf(props.leftRotation),
            Vector3f(props.scale),
            Quaternionf(props.rightRotation)
        )
    }

    private fun formatLocation(
        display: ItemDisplay
    ): String {
        val location = display.location

        return "${location.world.name} " +
                "${"%.2f".format(location.x)} " +
                "${"%.2f".format(location.y)} " +
                "%.2f".format(location.z)
    }
}