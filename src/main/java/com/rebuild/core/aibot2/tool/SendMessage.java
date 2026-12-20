/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.bizz.security.member.Team;
import cn.devezhao.commons.RegexUtils;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.bizz.Department;
import com.rebuild.core.privileges.bizz.User;
import com.rebuild.core.service.notification.Message;
import com.rebuild.core.service.notification.MessageBuilder;
import com.rebuild.core.support.License;
import com.rebuild.core.support.integration.SMSender;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.md.MarkdownUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/12/16
 */
public class SendMessage implements Tool {

    @Override
    public boolean isNeedConfirm() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    private static final int MAX_CONTENT_LENGTH = 4000;

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        List<String> toIdents = normalizeToUsers(args.get("toUsers"));
        if (toIdents.isEmpty()) {
            throw new KnownToolException("收件人 (toUsers) 不能为空，可传用户 ID/全名/用户名，或部门/团队的 ID/名称");
        }

        String content = StringUtils.trimToNull(args.getString("content"));
        if (content == null) {
            throw new KnownToolException("通知内容 (content) 不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new KnownToolException("通知内容 (content) 超出长度上限 " + MAX_CONTENT_LENGTH + " 字");
        }

        Set<ID> recipients = resolveRecipients(toIdents);

        List<String> channels = normalizeChannels(args.get("channels"));
        boolean sendNotification = channels.contains("notification");
        boolean sendSms = channels.contains("sms");
        boolean sendEmail = channels.contains("email");
        if (sendSms || sendEmail) {
            if (!License.isCommercial()) {
                throw new KnownToolException("短信/邮件通道需商业版，当前仅支持发送站内信");
            }
            if (sendSms && !SMSender.availableSMS()) {
                throw new KnownToolException("短信通道不可用，系统未配置短信服务");
            }
            if (sendEmail && !SMSender.availableMail()) {
                throw new KnownToolException("邮件通道不可用，系统未配置邮件服务");
            }
        }

        List<String> channelLabels = new ArrayList<>();
        if (sendNotification) channelLabels.add("站内信");
        if (sendSms) channelLabels.add("短信");
        if (sendEmail) channelLabels.add("邮件");

        if (!args.getBooleanValue("confirmed")) {
            JSONObject changes = new JSONObject(true);
            changes.put("收件人", recipientNames(recipients));
            changes.put("人数", recipients.size());
            changes.put("通道", channelLabels);
            changes.put("内容", content);
            return JSONUtils.toJSONObject(
                    new String[]{"status", "needConfirm", "changes", "message"},
                    new Object[]{"ok", true, changes,
                            "本次操作尚未执行。请将改动清单转述给用户并征求确认，"
                                    + "用户明确同意后再以相同参数并设置 confirmed=true 重新调用本工具执行"});
        }

        ID fromUser = UserContextHolder.getUser();
        int smsSkipped = 0;
        int emailSkipped = 0;
        for (ID toUser : recipients) {
            Message msg = MessageBuilder.createMessage(toUser, content, Message.TYPE_DEFAULT, null, fromUser);
            if (sendNotification) {
                Application.getNotifications().send(msg, sendSms, sendEmail);
                continue;
            }

            User recipient = Application.getUserStore().getUser(toUser);
            if (sendSms) {
                String mobile = recipient.getWorkphone();
                if (RegexUtils.isCNMobile(mobile)) {
                    SMSender.sendSMS(mobile, msg.getPlainMessage());
                } else {
                    smsSkipped++;
                }
            }
            if (sendEmail) {
                String email = recipient.getEmail();
                if (RegexUtils.isEMail(email)) {
                    String emailContent = MessageBuilder.formatMessage(MarkdownUtils.normalizeUrls(content));
                    SMSender.sendMail(email, msg.getTitle4Type(), emailContent);
                } else {
                    emailSkipped++;
                }
            }
        }

        StringBuilder result = new StringBuilder(String.format("已向 %d 位用户发送通知（%s）",
                recipients.size(), StringUtils.join(channelLabels, "、")));
        if (smsSkipped > 0) result.append("，").append(smsSkipped).append(" 位用户无有效手机号未发短信");
        if (emailSkipped > 0) result.append("，").append(emailSkipped).append(" 位用户无有效邮箱未发邮件");

        return JSONUtils.toJSONObject(
                new String[]{"status", "sent", "message"},
                new Object[]{"ok", recipients.size(), result.toString()});
    }

    /**
     * 兼容单个字符串或数组，默认 notification；可选 notification/sms/email
     *
     * @param channels
     * @return
     */
    private static List<String> normalizeChannels(Object channels) {
        List<String> result = new ArrayList<>();
        if (channels instanceof JSONArray) {
            for (Object o : (JSONArray) channels) {
                addChannel(result, o);
            }
        } else if (channels != null) {
            addChannel(result, channels);
        }
        if (result.isEmpty()) {
            result.add("notification");
        }
        return result;
    }

    private static void addChannel(List<String> result, Object o) {
        if (o == null || StringUtils.isBlank(o.toString())) return;
        String channel = o.toString().trim().toLowerCase();
        if (!"notification".equals(channel) && !"sms".equals(channel) && !"email".equals(channel)) {
            throw new KnownToolException("无效的通道 (channels): " + o
                    + "，可选值: notification=站内信, sms=短信, email=邮件");
        }
        if (!result.contains(channel)) {
            result.add(channel);
        }
    }

    /**
     * 兼容单个字符串或数组
     *
     * @param toUsers
     * @return
     */
    private static List<String> normalizeToUsers(Object toUsers) {
        List<String> idents = new ArrayList<>();
        if (toUsers instanceof JSONArray) {
            for (Object o : (JSONArray) toUsers) {
                if (o != null && StringUtils.isNotBlank(o.toString())) {
                    idents.add(o.toString().trim());
                }
            }
        } else if (toUsers != null && StringUtils.isNotBlank(toUsers.toString())) {
            idents.add(toUsers.toString().trim());
        }
        return idents;
    }

    /**
     * @param toIdents
     * @return
     */
    private static Set<ID> resolveRecipients(List<String> toIdents) {
        List<String> bizzIds = new ArrayList<>();
        for (String ident : toIdents) {
            ID bizzId = resolveRecipientId(ident);
            if (bizzId == null) {
                throw new KnownToolException("无法识别的收件人: " + ident
                        + "，可传用户 ID/全名/用户名，或部门/团队的 ID/名称");
            }
            bizzIds.add(bizzId.toLiteral());
        }

        // 部门/团队展开为成员，并过滤禁用用户
        Set<ID> users = UserHelper.parseUsers(bizzIds, null, true);
        if (users.isEmpty()) {
            throw new KnownToolException("收件人中没有有效用户（可能均已禁用或部门/团队无成员）");
        }
        return users;
    }

    /**
     * @param ident
     * @return
     */
    private static ID resolveRecipientId(String ident) {
        if (ID.isId(ident)) {
            ID id = ID.valueOf(ident);
            int entityCode = id.getEntityCode();
            if (entityCode != EntityHelper.User
                    && entityCode != EntityHelper.Department
                    && entityCode != EntityHelper.Team) {
                return null;
            }
            return Application.getUserStore().existsAny(id) ? id : null;
        }

        ID user = ToolHelper.resolveUser(ident);
        if (user != null) {
            return user;
        }

        for (Department dept : Application.getUserStore().getAllDepartments()) {
            if (ident.equalsIgnoreCase(dept.getName())) {
                return (ID) dept.getIdentity();
            }
        }
        for (Team team : Application.getUserStore().getAllTeams()) {
            if (ident.equalsIgnoreCase(team.getName())) {
                return (ID) team.getIdentity();
            }
        }
        return null;
    }

    /**
     * @param recipients
     * @return
     */
    private static List<String> recipientNames(Set<ID> recipients) {
        List<String> names = new ArrayList<>();
        for (ID id : recipients) {
            User user = Application.getUserStore().getUser(id);
            names.add(user == null ? id.toLiteral() : user.getName());
        }
        return names;
    }
}
