package dev.slne.nexo.furnitureplacer

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.nexomc.nexo.api.NexoFurniture
import com.nexomc.nexo.api.NexoItems
import com.nexomc.nexo.mechanics.furniture.FurnitureMechanic
import com.nexomc.nexo.mechanics.furniture.bed.FurnitureBed
import com.nexomc.nexo.mechanics.furniture.seats.FurnitureSeat
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin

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

        val nearby = world.getNearbyEntities(
            center,
            radius,
            radius,
            radius
        )

        val displays = nearby
            .filterIsInstance<ItemDisplay>()
            .filter { display ->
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
            "Export finished: $exported exported, $failed failed. World saved."
        )
    }

    private fun exportFurniture(display: ItemDisplay): Boolean {
        val mechanic = NexoFurniture.furnitureMechanic(display)

        if (mechanic == null) {
            logger.warning(
                "Nexo says ${display.uniqueId} is furniture, " +
                        "but no FurnitureMechanic was found."
            )

            return false
        }

        val furnitureId = mechanic.itemID

        logger.info(
            "Exporting furniture '$furnitureId' " +
                    "(${display.uniqueId}) at ${formatLocation(display)}"
        )

        NexoFurniture.updateFurniture(display)
        updateAdditionalFurnitureParts(display, mechanic)
        val runtimeItem = NexoFurniture.furnitureItem(display)

        if (runtimeItem == null || runtimeItem.type.isAir) {
            logger.warning(
                "Nexo returned AIR for furniture '$furnitureId' " +
                        "(${display.uniqueId})"
            )

            return false
        }

        val materializedItem = runtimeItem.clone()
        display.setItemStack(materializedItem)
        display.isPersistent = true

        val storedItem = display.itemStack
        if (storedItem.type.isAir) {
            logger.warning(
                "Furniture '$furnitureId' still has AIR after assigning " +
                        "the Nexo ItemStack."
            )

            return false
        }

        val nexoItemId = NexoItems.idFromItem(storedItem)

        logger.info(
            buildString {
                append("Materialized '$furnitureId'")
                append(" uuid=")
                append(display.uniqueId)
                append(" material=")
                append(storedItem.type)
                append(" nexoItemId=")
                append(nexoItemId)
                append(" transform=")
                append(display.transformation)
                append(" billboard=")
                append(display.billboard)
                append(" itemDisplay=")
                append(display.itemDisplayTransform)
            }
        )

        return true
    }

    private fun updateAdditionalFurnitureParts(
        display: ItemDisplay,
        mechanic: FurnitureMechanic
    ) {
        runCatching {
            mechanic.hitbox.refreshHitboxes(display, mechanic)
        }.onFailure {
            logger.warning(
                "Could not refresh hitboxes for ${display.uniqueId}: " +
                        "${it.message}"
            )
        }

        runCatching {
            FurnitureSeat.updateSeats(display, mechanic)
        }.onFailure {
            logger.warning(
                "Could not update seats for ${display.uniqueId}: " +
                        "${it.message}"
            )
        }

        runCatching {
            FurnitureBed.updateBeds(display, mechanic)
        }.onFailure {
            logger.warning(
                "Could not update beds for ${display.uniqueId}: " +
                        "${it.message}"
            )
        }

        runCatching {
            mechanic.light.refreshLights(display, mechanic)
        }.onFailure {
            logger.warning(
                "Could not refresh lights for ${display.uniqueId}: " +
                        "${it.message}"
            )
        }
    }

    private fun formatLocation(display: ItemDisplay): String {
        val location = display.location

        return "${location.world.name} " +
                "${"%.2f".format(location.x)} " +
                "${"%.2f".format(location.y)} " +
                "%.2f".format(location.z)
    }
}
