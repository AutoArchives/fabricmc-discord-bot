/*
 * Copyright (c) 2021, 2022 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.fabricmc.discord.bot;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.ToLongFunction;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.discord.bot.util.DiscordUtil;
import net.fabricmc.discord.io.Channel;
import net.fabricmc.discord.io.DiscordException;
import net.fabricmc.discord.io.Entity;
import net.fabricmc.discord.io.Message;
import net.fabricmc.discord.io.MessageAttachment;
import net.fabricmc.discord.io.MessageReference;
import net.fabricmc.discord.io.Role;
import net.fabricmc.discord.io.Server;
import net.fabricmc.discord.io.User;

public final class CachedMessage {
	CachedMessage(Message message) {
		this.id = message.getId();
		this.type = message.getType();
		this.channelId = message.getChannel().getId();

		User author = message.getAuthor();
		this.authorId = message.isFromWebhook() ? -1 : author.getId();

		this.content = message.getContent();
		this.editTime = message.getLastEditTime();
		MessageReference ref = message.getReference();
		this.reference = ref != null ? new CachedMessageReference(ref.getType(), ref.getChannelId(), ref.getMessageId()) : null;
		this.attachments = serializeAttachments(message.getAttachments());
		this.userMentions = serializeMentions(message.getMentionedUsers(), User::getId);
		this.roleMentions = serializeMentions(message.getMentionedRoles(), Role::getId);
		this.prev = null;
	}

	CachedMessage(CachedMessage prev, Message newMessage) {
		this.id = newMessage.getId();
		this.type = newMessage.getType();
		this.channelId = newMessage.getChannel().getId();

		User author = newMessage.getAuthor();
		this.authorId = newMessage.isFromWebhook() ? -1 : author.getId();

		String content = newMessage.getContent();
		this.content = content.equals(prev.content) ? prev.content : content;

		this.editTime = newMessage.getLastEditTime();

		MessageReference ref = newMessage.getReference();
		CachedMessageReference refObj;

		if (ref == null) {
			refObj = null;
		} else if (prev.reference != null && prev.reference.isSameAs(ref)) {
			refObj = prev.reference;
		} else {
			refObj = new CachedMessageReference(ref.getType(), ref.getChannelId(), ref.getMessageId());
		}

		this.reference = refObj;

		List<? extends MessageAttachment> attachments = newMessage.getAttachments();
		this.attachments = compareArrayWithList(prev.attachments, attachments, (a, b) -> a.isSameAs(b)) ? prev.attachments : serializeAttachments(attachments);
		List<? extends User> mentionedUsers = newMessage.getMentionedUsers();
		this.userMentions = compareEntityArrayWithList(prev.userMentions, mentionedUsers) ? prev.getUserMentions() : serializeMentions(mentionedUsers, User::getId);
		List<? extends Role> mentionedRoles = newMessage.getMentionedRoles();
		this.roleMentions = compareEntityArrayWithList(prev.roleMentions, mentionedRoles) ? prev.getRoleMentions() : serializeMentions(mentionedRoles, Role::getId);

		this.prev = prev;
	}

	private static CachedMessageAttachment[] serializeAttachments(List<? extends MessageAttachment> list) {
		int size = list.size();
		if (size == 0) return emptyAttachments;

		CachedMessageAttachment[] ret = new CachedMessageAttachment[size];

		for (int i = 0; i < size; i++) {
			ret[i] = new CachedMessageAttachment(list.get(i));
		}

		return ret;
	}

	private static <T> long[] serializeMentions(List<T> list, ToLongFunction<T> serializer) {
		int size = list.size();
		if (size == 0) return emptyMentions;

		long[] ret = new long[size];

		for (int i = 0; i < size; i++) {
			ret[i] = serializer.applyAsLong(list.get(i));
		}

		return ret;
	}

	private static <T, U> boolean compareArrayWithList(T[] array, List<U> list, BiPredicate<T, U> comparator) {
		int size = array.length;
		if (list.size() != size) return false;
		if (size == 0) return true;

		for (int i = 0; i < size; i++) {
			if (!comparator.test(array[i], list.get(i))) return false;
		}

		return true;
	}

	private static boolean compareEntityArrayWithList(long[] array, List<? extends Entity> list) {
		int size = array.length;
		if (list.size() != size) return false;
		if (size == 0) return true;

		for (int i = 0; i < size; i++) {
			if (array[i] != list.get(i).getId()) return false;
		}

		return true;
	}

	public long getId() {
		return id;
	}

	public Message.Type getType() {
		return type;
	}

	public Instant getCreationTime() {
		return DiscordUtil.getCreationTime(id);
	}

	public long getChannelId() {
		return channelId;
	}

	public @Nullable Channel getChannel(Server server) {
		return server.getTextChannel(channelId);
	}

	public long getAuthorDiscordId() {
		return authorId;
	}

	public String getContent() {
		return content;
	}

	public CachedMessageReference getReference() {
		return reference;
	}

	public CachedMessageAttachment[] getAttachments() {
		return attachments;
	}

	public long[] getUserMentions() {
		return userMentions;
	}

	public long[] getRoleMentions() {
		return roleMentions;
	}

	public boolean isDeleted() {
		return deleted;
	}

	public @Nullable CachedMessage getPrev() {
		return prev;
	}

	public @Nullable Instant getEditTime() {
		return editTime;
	}

	void setDeleted() {
		deleted = true;
	}

	public boolean delete(Server server, String reason) throws DiscordException {
		if (isDeleted()) return true;

		Channel channel = getChannel(server);
		if (channel == null) return false;

		channel.deleteMessage(id, reason); // TODO: catch exc and return false
		deleted = true;

		return true;
	}

	public @Nullable Message toMessage(Server server) throws DiscordException {
		Channel channel = getChannel(server);
		if (channel == null) return null;

		return channel.getMessage(id); // TODO: catch exc and return null
	}

	/**
	 * @return <0 / 0 / >0 for this being older / same / newer
	 */
	public int compareCreationTime(CachedMessage o) {
		return Long.compareUnsigned(id >>> 22, o.id >>> 22);
	}

	public boolean isSameAs(CachedMessage o) {
		return id == o.id
				&& type == o.type
				&& channelId == o.channelId
				&& authorId == o.authorId
				&& Objects.equals(content, o.content)
				&& Objects.equals(reference, o.reference)
				&& Arrays.equals(attachments, o.attachments)
				&& Arrays.equals(userMentions, o.userMentions)
				&& Arrays.equals(roleMentions, o.roleMentions);
	}

	public record CachedMessageReference(MessageReference.Type type, long channelId, long  messageId) {
		public boolean isSameAs(MessageReference o) {
			return type == o.getType()
					&& channelId == o.getChannelId()
					&& messageId == o.getMessageId();
		}
	}

	private static final CachedMessageAttachment[] emptyAttachments = new CachedMessageAttachment[0];
	private static final long[] emptyMentions = new long[0];

	private final long id;
	private final Message.Type type;
	private final long channelId;
	private final long authorId;
	private final String content;
	private final Instant editTime;
	private final CachedMessageReference reference;
	private final CachedMessageAttachment[] attachments;
	private final long[] userMentions;
	private final long[] roleMentions;
	private volatile boolean deleted;

	final CachedMessage prev;
}