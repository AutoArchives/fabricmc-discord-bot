/*
 * Copyright (c) 2026 FabricMC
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

package net.fabricmc.discord.ioimpl.jda;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import net.dv8tion.jda.api.audit.ActionType;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.ISnowflake;
import net.dv8tion.jda.api.entities.UserSnowflake;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.ErrorResponse;

import net.fabricmc.discord.io.DiscordException;
import net.fabricmc.discord.io.DiscordImplUtil;
import net.fabricmc.discord.io.Emoji;
import net.fabricmc.discord.io.InvalidUserException;
import net.fabricmc.discord.io.Server;
import net.fabricmc.discord.io.Wrapper;

public class ServerImpl implements Server {
	private static final Wrapper<Guild, ServerImpl> WRAPPER = new Wrapper<>(ISnowflake::getIdLong);

	private final Guild wrapped;
	private final DiscordImpl discord;
	private volatile MemberImpl yourself;

	ServerImpl(Guild wrapped, DiscordImpl discord) {
		Objects.requireNonNull(wrapped, "null wrapped");
		Objects.requireNonNull(discord, "null discord");

		this.wrapped = wrapped;
		this.discord = discord;
	}

	@Override
	public DiscordImpl getDiscord() {
		return discord;
	}

	@Override
	public long getId() {
		return wrapped.getIdLong();
	}

	@Override
	public ChannelImpl getChannel(long id) {
		return ChannelImpl.wrap(wrapped.getGuildChannelById(id), discord, this);
	}

	@Override
	public List<ChannelImpl> getChannels() {
		return DiscordImplUtil.wrap(wrapped.getChannels(), r -> ChannelImpl.wrap(r, discord, this));
	}

	@Override
	public List<ChannelImpl> getChannelsFiltered(Predicate<String> nameFilter) {
		List<GuildChannel> res = wrapped.getChannels();
		List<ChannelImpl> ret = new ArrayList<>(5);

		for (GuildChannel channel : res) {
			if (nameFilter.test(channel.getName())) {
				ret.add(ChannelImpl.wrap(channel, discord, this));
			}
		}

		return ret;
	}

	@Override
	public List<ChannelImpl> getThreads() {
		List<ThreadChannel> res = wrapped.getThreadChannels();
		if (res.isEmpty()) return Collections.emptyList();

		List<ChannelImpl> ret = new ArrayList<>(res.size());

		for (ThreadChannel c : res) {
			ret.add(ChannelImpl.wrap(c, discord, this));
		}

		return ret;
	}

	@Override
	public MemberImpl getMember(long id) {
		try {
			return MemberImpl.wrap(wrapped.isLoaded() ? wrapped.getMemberById(id) : wrapped.retrieveMemberById(id).complete(), null, this);
		} catch (ErrorResponseException e) {
			if (e.getErrorResponse() == ErrorResponse.UNKNOWN_MEMBER
					|| e.getErrorResponse() == ErrorResponse.UNKNOWN_USER) {
				return null;
			} else {
				throw e;
			}
		}
	}

	@Override
	public MemberImpl getMember(String username, String discriminator) {
		return MemberImpl.wrap(wrapped.getMemberByTag(username, discriminator), null, this);
	}

	@Override
	public Collection<MemberImpl> getMembers() {
		return DiscordImplUtil.wrap(wrapped.loadMembers().get(), r -> MemberImpl.wrap(r, null, this));
	}

	@Override
	public Collection<MemberImpl> getMembersFiltered(Predicate<String> nameFilter, boolean testServerNick, boolean testGlobalNick, boolean testUsername) {
		return DiscordImplUtil.wrap(wrapped.findMembers(m -> {
			String name;

			return testServerNick && (name = m.getNickname()) != null && nameFilter.test(name)
					|| testGlobalNick && (name = m.getUser().getGlobalName()) != null && nameFilter.test(name)
					|| testUsername && nameFilter.test(m.getUser().getName());
		}).get(),
				r -> MemberImpl.wrap(r, null, this));
	}

	@Override
	public MemberImpl getYourself() {
		MemberImpl ret = yourself;

		if (ret == null) {
			ret = new MemberImpl(wrapped.getSelfMember(), discord.getYourself(), this);
			yourself = ret;
		}

		return ret;
	}

	@Override
	public Emoji getEmoji(long id) {
		return EmojiImpl.wrap(wrapped.getEmojiById(id), discord);
	}

	@Override
	public RoleImpl getEveryoneRole() {
		return RoleImpl.wrap(wrapped.getPublicRole(), discord, this);
	}

	@Override
	public RoleImpl getRole(long id) {
		return RoleImpl.wrap(wrapped.getRoleById(id), discord, this);
	}

	@Override
	public Ban getBan(long userId) {
		try {
			net.dv8tion.jda.api.entities.Guild.Ban res = wrapped.retrieveBan(UserSnowflake.fromId(userId)).complete();

			return new Ban(this, UserImpl.wrap(res.getUser(), discord), res.getReason());
		} catch (ErrorResponseException e) {
			if (e.getErrorResponse() == ErrorResponse.UNKNOWN_BAN) return null;
			throw e;
		}
	}

	@Override
	public List<Ban> getBans() {
		List<Ban> ret = new ArrayList<>();

		for (Guild.Ban ban : wrapped.retrieveBanList()) {
			ret.add(new Ban(this, UserImpl.wrap(ban.getUser(), discord), ban.getReason()));
		}

		return ret;
	}

	@Override
	public void ban(long userId, Duration messageDeleteionTimeframe, String reason) throws InvalidUserException, DiscordException {
		try {
			wrapped.ban(UserSnowflake.fromId(userId), (int) Math.min(Integer.MAX_VALUE, messageDeleteionTimeframe.getSeconds()), TimeUnit.SECONDS).reason(reason).complete();
		} catch (ErrorResponseException e) {
			if (e.getErrorResponse() == ErrorResponse.UNKNOWN_USER) throw new InvalidUserException(userId);
			throw DiscordProviderImpl.wrapException(e);
		}
	}

	@Override
	public void unban(long userId, String reason) throws InvalidUserException, DiscordException {
		try {
			wrapped.unban(UserSnowflake.fromId(userId)).reason(reason).complete();
		} catch (ErrorResponseException e) {
			if (e.getErrorResponse() == ErrorResponse.UNKNOWN_USER) throw new InvalidUserException(userId);
			throw DiscordProviderImpl.wrapException(e);
		}
	}

	@Override
	public List<AuditLogEntry> getAuditLog(AuditLogType type, int count) {
		List<net.dv8tion.jda.api.audit.AuditLogEntry> res = wrapped.retrieveAuditLogs().type(type != null ? ActionType.from(type.id) : null).cache(false).takeAsync(count).join();

		return DiscordImplUtil.wrap(res, r -> new AuditLogEntry(r.getIdLong(),
				AuditLogType.fromId(r.getTypeRaw()),
				r.getUserIdLong(), UserImpl.wrap(r.getUser(), discord),
				r.getTargetIdLong(), DiscordImplUtil.getAuditLogTarget(AuditLogType.fromId(r.getTypeRaw()).targetType, r.getTargetIdLong(), this),
				r.getReason()));
	}

	@Override
	public boolean hasAllMembersInCache() {
		return wrapped.isLoaded();
	}

	@Override
	public String toString() {
		return wrapped.toString();
	}

	static ServerImpl wrap(Guild server, DiscordImpl discord) {
		if (server == null) return null;

		return WRAPPER.wrap(server, s -> new ServerImpl(s, discord));
	}

	Guild unwrap() {
		return wrapped;
	}
}
