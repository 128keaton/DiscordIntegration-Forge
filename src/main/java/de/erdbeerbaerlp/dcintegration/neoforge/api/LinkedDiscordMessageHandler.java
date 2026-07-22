package de.erdbeerbaerlp.dcintegration.neoforge.api;

import de.erdbeerbaerlp.dcintegration.common.DiscordIntegration;
import de.erdbeerbaerlp.dcintegration.common.api.DiscordEventHandler;
import de.erdbeerbaerlp.dcintegration.common.storage.Configuration;
import de.erdbeerbaerlp.dcintegration.common.storage.Localization;
import de.erdbeerbaerlp.dcintegration.common.storage.linking.LinkManager;
import de.erdbeerbaerlp.dcintegration.common.storage.linking.PlayerLink;
import de.erdbeerbaerlp.dcintegration.common.util.ComponentUtils;
import de.erdbeerbaerlp.dcintegration.common.util.MessageUtils;
import dcshadow.net.kyori.adventure.text.Component;
import dcshadow.net.kyori.adventure.text.TextReplacementConfig;
import dcshadow.net.kyori.adventure.text.event.ClickEvent;
import dcshadow.net.kyori.adventure.text.event.HoverEvent;
import dcshadow.net.kyori.adventure.text.format.Style;
import dcshadow.net.kyori.adventure.text.format.TextColor;
import dcshadow.net.kyori.adventure.text.format.TextDecoration;
import dcshadow.net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import dcshadow.dev.vankka.mcdiscordreserializer.minecraft.MinecraftSerializer;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.sticker.Sticker;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.UUID;

public final class LinkedDiscordMessageHandler extends DiscordEventHandler {
    @Override
    public boolean onDiscordMessagePre(final MessageReceivedEvent ev) {
        final DiscordIntegration dc = DiscordIntegration.INSTANCE;
        if (dc == null) return false;
        if (Localization.instance().ingame_discordMessage.isBlank()) return false;
        if (!ev.getChannelType().equals(ChannelType.TEXT)) return false;
        if (ev.getAuthor().getId().equals(dc.getJDA().getSelfUser().getId())) return false;

        final String targetChannelId = Configuration.instance().advanced.chatInputChannelID.equals("default")
                ? dc.getChannel().getId()
                : Configuration.instance().advanced.chatInputChannelID;
        if (!ev.getChannel().getId().equals(targetChannelId)) return false;

        final PlayerLink link = LinkManager.getLink(ev.getAuthor().getId(), null);
        if (link == null) return false;
        if (ev.isWebhookMessage()) return false;

        final List<MessageEmbed> embeds = ev.getMessage().getEmbeds();
        String msg = ev.getMessage().getContentDisplay();
        msg = MessageUtils.formatEmoteMessage(ev.getMessage().getMentions().getCustomEmojis(), msg);
        final Component attachmentComponent = getAttachmentComp(ev, embeds);
        @SuppressWarnings("unchecked")
        final Component outMsg = MinecraftSerializer.INSTANCE.serialize(msg.replace("\n", "\\n"), DiscordIntegration.mcSerializerOptions);
        final Message reply = ev.getMessage().getReferencedMessage();
        final boolean hasReply = reply != null;

        Component out = LegacyComponentSerializer.legacySection().deserialize(hasReply
                ? Localization.instance().ingame_discordReplyMessage
                : Localization.instance().ingame_discordMessage);

        final TextReplacementConfig msgReplacer = ComponentUtils.replaceLiteral("%msg%", ComponentUtils.makeURLsClickable(outMsg.replaceText(ComponentUtils.replaceLiteral("\\n", Component.newline()))));
        final TextReplacementConfig idReplacer = ComponentUtils.replaceLiteral("%id%", ev.getAuthor().getId());
        final Component user = buildUserComponent(ev.getAuthor(), ev.getMember(), getMcNameFromDiscordUser(link));
        out = out.replaceText(ComponentUtils.replaceLiteral("%user%", user)).replaceText(idReplacer).replaceText(msgReplacer);

        if (hasReply) {
            final Member replyMember = reply.isWebhookMessage() ? null : dc.getMemberById(reply.getAuthor().getIdLong());
            final Component repUser = buildUserComponent(reply.getAuthor(), replyMember, getMcNameFromDiscordUser(LinkManager.getLink(reply.getAuthor().getId(), null)));
            out = out.replaceText(ComponentUtils.replaceLiteral("%ruser%", repUser));
            final String repMsg = MessageUtils.formatEmoteMessage(reply.getMentions().getCustomEmojis(), reply.getContentDisplay());
            final Component replyMsg = MinecraftSerializer.INSTANCE.serialize(repMsg.replace("\n", "\\n"), DiscordIntegration.mcSerializerOptions);
            out = out.replaceText(ComponentUtils.replaceLiteral("%rmsg%", ComponentUtils.makeURLsClickable(replyMsg.replaceText(ComponentUtils.replaceLiteral("\\n", Component.newline())))));
        }

        out = ComponentUtils.append(out, attachmentComponent);
        dc.getServerInterface().sendIngameMessage(out);
        dc.callEventC((e) -> e.onDiscordMessagePost(ev));
        return true;
    }

    private static @NotNull Component buildUserComponent(final User user, final Member member, final String mcName) {
        final String displayName = member != null ? member.getEffectiveName() : user.getName();
        final String fallbackName = user.getName();
        final String baseName = displayName.isBlank() ? fallbackName : displayName;

        final Style.Builder memberStyle = Style.style();
        if (Configuration.instance().messages.discordRoleColorIngame && member != null) {
            memberStyle.color(TextColor.color(member.getColorRaw()));
        }
        final Style styled = memberStyle
                .clickEvent(ClickEvent.suggestCommand("<@" + user.getId() + ">"))
                .hoverEvent(HoverEvent.showText(Component.text(
                        Localization.instance().discordUserHover
                                .replace("%user#tag%", user.getAsTag())
                                .replace("%user%", member != null ? member.getEffectiveName() : user.getName())
                                .replace("%id%", user.getId())
                )))
                .build();

        Component renderedUser = Component.text(baseName).style(styled);
        if (mcName != null && !mcName.isBlank()) {
            renderedUser = Component.text("[" + mcName + "] ").style(styled).append(renderedUser);
        }
        if (member != null && member.getUser().isBot()) {
            renderedUser = ComponentUtils.append(renderedUser, Component.text("[BOT]").style(Style.style().color(TextColor.color(0x5865F2)).hoverEvent(HoverEvent.showText(Component.text(Localization.instance().bot)))));
        }
        return renderedUser;
    }

    private static String getMcNameFromDiscordUser(final PlayerLink link) {
        if (link == null) return null;
        if (!Configuration.instance().linking.enableLinking) return null;
        final String uuid = !link.mcPlayerUUID.isBlank() ? link.mcPlayerUUID : link.floodgateUUID;
        if (uuid == null || uuid.isBlank()) return null;
        try {
            return DiscordIntegration.INSTANCE.getServerInterface().getNameFromUUID(UUID.fromString(uuid));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @NotNull
    private static Component getAttachmentComp(final MessageReceivedEvent ev, final List<MessageEmbed> embeds) {
        Component attachmentComponent = Component.empty();
        if (!ev.getMessage().getAttachments().isEmpty()) {
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.newline());
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text(Localization.instance().attachment + ":").decorate(TextDecoration.UNDERLINED));
        }
        for (Message.Attachment a : ev.getMessage().getAttachments()) {
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.newline());
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text(a.getFileName()).decorate(TextDecoration.UNDERLINED).color(TextColor.color(0x06, 0x45, 0xAD)).clickEvent(ClickEvent.openUrl(a.getUrl())));
        }
        for (MessageEmbed e : embeds) {
            if (e.isEmpty()) continue;
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text("\n-----[" + Localization.instance().embed + "]-----\n"));
            if (e.getAuthor() != null && e.getAuthor().getName() != null && !e.getAuthor().getName().trim().isEmpty()) {
                attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text(e.getAuthor().getName() + "\n").decorate(TextDecoration.BOLD).decorate(TextDecoration.ITALIC));
            }
            if (e.getTitle() != null && !e.getTitle().trim().isEmpty()) {
                attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text(e.getTitle() + "\n").decorate(TextDecoration.BOLD));
            }
            if (e.getDescription() != null && !e.getDescription().trim().isEmpty()) {
                attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text(Localization.instance().embedMessage + ":\n" + e.getDescription() + "\n"));
            }
            if (e.getImage() != null && e.getImage().getUrl() != null && !e.getImage().getUrl().isEmpty()) {
                attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text(Localization.instance().embedImage + ": " + e.getImage().getUrl() + "\n"));
            }
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text("\n-----------------"));
        }
        for (Sticker s : ev.getMessage().getStickers()) {
            attachmentComponent = ComponentUtils.append(attachmentComponent, Component.text("\n" + Localization.instance().sticker + ": " + s.getName()));
        }
        return attachmentComponent;
    }
}
