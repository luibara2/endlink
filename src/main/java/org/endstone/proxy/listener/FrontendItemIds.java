package org.endstone.proxy.listener;

import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.ItemStackRequest;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.CraftResultsDeprecatedAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.itemstack.request.action.ItemStackRequestAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.InventoryActionData;
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.ItemUseTransaction;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.InventoryTransactionPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemStackRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.MobEquipmentPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerAuthInputPacket;
import org.cloudburstmc.protocol.common.DefinitionRegistry;

import java.util.List;

final class FrontendItemIds {
    private FrontendItemIds() {
    }

    static void translate(BedrockPacket packet, DefinitionRegistry<ItemDefinition> items) {
        if (items == null) {
            return;
        }
        if (packet instanceof MobEquipmentPacket equipment) {
            equipment.setItem(translate(equipment.getItem(), items));
        } else if (packet instanceof InventoryTransactionPacket transaction) {
            transaction.setItemInHand(translate(transaction.getItemInHand(), items));
            translate(transaction.getActions(), items);
        } else if (packet instanceof PlayerAuthInputPacket input) {
            ItemUseTransaction use = input.getItemUseTransaction();
            if (use != null) {
                use.setItemInHand(translate(use.getItemInHand(), items));
                translate(use.getActions(), items);
            }
        } else if (packet instanceof ItemStackRequestPacket requests) {
            for (ItemStackRequest request : requests.getRequests()) {
                for (ItemStackRequestAction action : request.getActions()) {
                    if (action instanceof CraftResultsDeprecatedAction results) {
                        ItemData[] crafted = results.getResultItems();
                        for (int index = 0; index < crafted.length; index++) {
                            crafted[index] = translate(crafted[index], items);
                        }
                    }
                }
            }
        }
    }

    private static void translate(List<InventoryActionData> actions, DefinitionRegistry<ItemDefinition> items) {
        for (int index = 0; index < actions.size(); index++) {
            InventoryActionData action = actions.get(index);
            ItemData from = translate(action.getFromItem(), items);
            ItemData to = translate(action.getToItem(), items);
            if (from != action.getFromItem() || to != action.getToItem()) {
                actions.set(index, new InventoryActionData(
                        action.getSource(), action.getSlot(), from, to, action.getStackNetworkId()));
            }
        }
    }

    private static ItemData translate(ItemData item, DefinitionRegistry<ItemDefinition> items) {
        if (item == null || item.getDefinition() == null) {
            return item;
        }
        ItemDefinition translated = items.getDefinition(item.getDefinition().getRuntimeId());
        if (translated == null || translated.getRuntimeId() == item.getDefinition().getRuntimeId()) {
            return item;
        }
        return item.toBuilder().definition(translated).build();
    }
}
