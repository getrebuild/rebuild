/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.privileges;

import cn.devezhao.bizz.privileges.Permission;
import cn.devezhao.bizz.privileges.impl.BizzPermission;
import cn.devezhao.bizz.security.AccessDeniedException;
import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.EncryptUtils;
import cn.devezhao.persist4j.PersistManagerFactory;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.cache.CommonsCache;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.bizz.User;
import com.rebuild.core.service.BaseService;
import com.rebuild.core.service.DataSpecificationException;
import com.rebuild.core.service.TransactionManual;
import com.rebuild.core.service.notification.Message;
import com.rebuild.core.service.notification.MessageBuilder;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.License;
import com.rebuild.core.support.NeedRbvException;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.general.RecordBuilder;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.i18n.LanguageBundle;
import com.rebuild.core.support.integration.SMSender;
import com.rebuild.core.support.task.TaskExecutors;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.BlockList;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.md.MarkdownUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

import static com.rebuild.core.support.ConfigurationItem.PasswordExpiredDays;

/**
 * for User
 *
 * @author Zixin (RB)
 * @since 07/25/2018
 */
@Slf4j
@Service
public class UserService extends BaseService {

    // 系统用户
    public static final ID SYSTEM_USER = ID.valueOf("001-0000000000000000");
    // 管理员
    public static final ID ADMIN_USER = ID.valueOf("001-0000000000000001");
    // Rex AI 助手
    public static final ID AIBOT_USER = ID.valueOf("001-0000000000000002");

    protected UserService(PersistManagerFactory aPMFactory) {
        super(aPMFactory);
    }

    @Override
    public int getEntityCode() {
        return EntityHelper.User;
    }

    @Override
    public Record create(Record record) {
        return create(record, true);
    }

    /**
     * @param record
     * @param notifyUser
     * @return
     */
    private Record create(Record record, boolean notifyUser) {
        // 排除系统用户（SYSTEM_USER/AIBOT_USER）
        if (Application.getUserStore().getAllUsers().length - 2 >= 50) {
            if (!License.isRbvAttached()) throw new NeedRbvException(Language.L("用户数量超出免费版限制"));
        }

        checkAdminGuard(BizzPermission.CREATE, null);

        final String passwd = record.getString("password");
        saveBefore(record);
        record = super.create(record);
        Application.getUserStore().refreshUser(record.getPrimary());

        if (notifyUser) {
            // 新用户首次登录强制修改初始口令（2天内有效，自助注册不标记）
            Application.getCommonsCache().put("MustChangePwd:" + record.getPrimary(), "2", CommonsCache.TS_DAY * 2);
            notifyNewUser(record, passwd);
        }
        return record;
    }

    @Override
    public Record update(Record record) {
        checkAdminGuard(BizzPermission.UPDATE, record.getPrimary());

        saveBefore(record);
        Record r = super.update(record);
        Application.getUserStore().refreshUser(record.getPrimary());

        // @see #getPasswdExpiredDayLeft
        if (record.hasValue("password")) {
            String key = PasswordExpiredDays.name() + r.getPrimary();
            RebuildConfiguration.setCustomValue(key,
                    CalendarUtils.getUTCDateTimeFormat().format(CalendarUtils.now()));
        }

        return r;
    }

    @Override
    public int delete(ID recordId) {
        if (UserHelper.isSuperAdmin(recordId)) {
            throw new OperationDeniedException(Language.L("内置用户禁止删除"));
        }

        checkAdminGuard(BizzPermission.DELETE, null);

        if (checkHasUsed(recordId)) {
            throw new OperationDeniedException(Language.L("已使用过的用户禁止删除"));
        }

        // 1.清理配置
        String dsql = String.format("delete from `layout_config` where `CREATED_BY` = '%s'", recordId);
        Application.getSqlExecutor().execute(dsql);

        // 2.删除三方
        String dsql2 = String.format("delete from `external_user` where `BIND_USER` = '%s'", recordId);
        Application.getSqlExecutor().execute(dsql2);

        // 3.删除并刷新缓存
        super.delete(recordId);
        Application.getUserStore().removeUser(recordId);

        return 1;
    }

    /**
     * @param record
     */
    protected void saveBefore(Record record) {
        if (record.hasValue("loginName")) {
            checkLoginName(record.getString("loginName"));
        }

        if (record.hasValue("jobNumber")) {
            checkJobNumber(record.getString("jobNumber"));
        }

        if (record.hasValue("password")) {
            String password = CommonsUtils.maxstr(record.getString("password"), 32);
            checkPassword(password);
            record.setString("password", EncryptUtils.toSHA256Hex(password));
        }

        if (record.hasValue("email") && Application.getUserStore().existsUser(record.getString("email"))) {
            throw new DataSpecificationException(Language.L("邮箱已存在"));
        }

        if (record.getPrimary() == null && !record.hasValue("fullName")) {
            record.setString("fullName", record.getString("loginName").toUpperCase());
        }

        if (record.hasValue("fullName")) {
            UserHelper.generateAvatar(record.getString("fullName"), true);
        }

        if (UserHelper.isSuperAdmin(record.getPrimary())) {
            Boolean b = record.getBoolean("isDisabled");
            if (b != null && b) throw new OperationDeniedException("内置用户不能禁用");

            ID deptIdNew = record.getID("deptId");
            if (DepartmentService.ROOT_DEPT.equals(deptIdNew)) deptIdNew = null;
            ID roleIdNew = record.getID("roleId");
            if (RoleService.ADMIN_ROLE.equals(roleIdNew)) roleIdNew = null;

            if (deptIdNew != null || roleIdNew != null) {
                throw new OperationDeniedException("内置用户不能修改部门或角色");
            }
        }
    }

    /**
     * @param loginName
     * @throws DataSpecificationException
     */
    private void checkLoginName(String loginName) throws DataSpecificationException {
        if (loginName.length() < 4) {
            throw new DataSpecificationException(Language.L("用户名不能小于 4 位"));
        }

        if (Application.getUserStore().existsUser(loginName)) {
            throw new DataSpecificationException(Language.L("用户名已存在"));
        }

        if (!CommonsUtils.isPlainText(loginName) || BlockList.isBlock(loginName)) {
            throw new DataSpecificationException(Language.L("用户名无效"));
        }
    }

    /**
     * @param jobNumber
     * @throws DataSpecificationException
     */
    private void checkJobNumber(String jobNumber) throws DataSpecificationException {
        if (StringUtils.isBlank(jobNumber)) return;

        // TODO 工号为保留字段，后续增加更多特性
        Object[] e = Application.createQueryNoFilter(
                "select userId from User where jobNumber = ?")
                .setParameter(1, jobNumber)
                .unique();
        if (e != null) {
            log.warn("工号已存在:{}", jobNumber);
//            throw new DataSpecificationException(Language.L("工号已存在"));
        }
    }

    /**
     * @param action
     * @param user
     * @see AdminGuard
     */
    private void checkAdminGuard(Permission action, ID user) {
        ID currentUser = UserContextHolder.getUser();
        if (UserHelper.isAdmin(currentUser)) return;

        if (action == BizzPermission.CREATE || action == BizzPermission.DELETE) {
            throw new AccessDeniedException(Language.L("无操作权限"));
        }

        // 用户可自己改自己
        if (action == BizzPermission.UPDATE && currentUser.equals(user)) return;
        throw new AccessDeniedException(Language.L("无操作权限"));
    }

    /**
     * 检查密码是否符合安全策略
     *
     * @param password
     * @throws DataSpecificationException
     */
    private void checkPassword(String password) throws DataSpecificationException {
        if (password.length() < 6) {
            throw new DataSpecificationException(Language.L("密码不能小于 6 位"));
        }

        int policy = RebuildConfiguration.getInt(ConfigurationItem.PasswordPolicy);
        if (policy <= 1) return;

        int countUpper = 0;
        int countLower = 0;
        int countDigit = 0;
        int countSpecial = 0;
        for (char ch : password.toCharArray()) {
            if (Character.isUpperCase(ch)) {
                countUpper++;
            } else if (Character.isLowerCase(ch)) {
                countLower++;
            } else if (Character.isDigit(ch)) {
                countDigit++;
            } else if (CommonsUtils.isSpecialChar(ch)) {
                countSpecial++;
            }
        }

        if (countUpper == 0 || countLower == 0 || countDigit == 0) {
            throw new DataSpecificationException(Language.L("密码不能小于 6 位，且必须包含数字和大小写字母"));
        }
        if (policy >= 3 && (countSpecial == 0 || password.length() < 10)) {
            throw new DataSpecificationException(Language.L("密码不能小于 10 位，且必须包含数字和大小写字母及特殊字符"));
        }
    }

    private boolean notifyNewUser(Record newUser, String passwd) {
        String appName = RebuildConfiguration.get(ConfigurationItem.AppName);
        String homeUrl = RebuildConfiguration.getHomeUrl();

        LanguageBundle dl = Language.getDefaultBundle();
        String content = dl.L(
                "系统管理员已经为你开通了 %s 账号！以下为你的登录信息，请妥善保管。 [] 登录账号 : **%s** [] 登录密码 : **%s** [] 登录地址 : [%s](%s) [][] 首次登录，建议你立即修改登录密码。修改方式 : 登录后点击右上角头像 - 个人设置 - 安全设置 - 更改密码",
                appName, newUser.getString("loginName"), passwd, homeUrl, homeUrl);

        // 邮件
        if (SMSender.availableMail() && newUser.hasValue("email")) {
            final String emailContent = content;
            TransactionManual.registerAfterCommit(() ->
                    SMSender.sendMailQuietly(newUser.getString("email"), dl.L("你的账号已就绪"), emailContent));
        }

        // v4.3 内部消息
        content = MarkdownUtils.cleanMarks(content);
        Application.getNotifications().send(MessageBuilder.createMessage(newUser.getPrimary(), content));

        return true;
    }

    /**
     * @param user
     * @param deptNew
     * @param roleNew
     * @param roleAppends
     * @param enableNew
     */
    public void updateEnableUser(ID user, ID deptNew, ID roleNew, ID[] roleAppends, Boolean enableNew) {
        updateEnableUser(user, deptNew, roleNew, roleAppends, enableNew, null);
    }

    /**
     * xxxNew 值为 null 表示不做修改
     *
     * @param user
     * @param deptNew 新部门
     * @param roleNew 新角色
     * @param roleAppends 附加角色
     * @param enableNew 激活状态
     * @param passwdNew 新密码
     */
    public void updateEnableUser(ID user, ID deptNew, ID roleNew, ID[] roleAppends, Boolean enableNew, String passwdNew) {
        User enUser = Application.getUserStore().getUser(user);
        // 当前是从未激活状态
        final boolean beforeUnEnabled = enUser.isDisabled()
                && (enUser.getOwningDept() == null || enUser.getOwningRole() == null);

        ID deptOld = null;
        // 检查是否需要更新部门
        if (deptNew != null) {
            deptOld = enUser.getOwningBizUnit() == null ? null : (ID) enUser.getOwningBizUnit().getIdentity();
            if (deptNew.equals(deptOld)) {
                deptNew = null;
                deptOld = null;
            }
        }

        // 检查是否需要更新角色
        if (enUser.getOwningRole() != null && enUser.getOwningRole().getIdentity().equals(roleNew)) {
            roleNew = null;
        }

        Record record = EntityHelper.forUpdate(user, UserContextHolder.getUser());
        boolean changed = false;
        if (deptNew != null) {
            record.setID("deptId", deptNew);
            changed = true;
        }
        if (roleNew != null) {
            record.setID("roleId", roleNew);
            changed = true;
        }
        if (enableNew != null) {
            record.setBoolean("isDisabled", !enableNew);
            changed = true;
        }
        if (passwdNew != null) {
            record.setString("password", passwdNew);
            changed = true;
        }

        if (changed) {
            saveBefore(record);
            super.update(record);
        }

        if (roleAppends != null) {
            if (updateRoleAppends(user, roleAppends)) changed = true;
        }

        if (changed) {
            Application.getUserStore().refreshUser(user);
        }

        // 改变记录的所属部门
        // 并发修改可能导致数据紊乱
        if (deptOld != null) {
            TaskExecutors.submit(
                    new ChangeOwningDeptTask(user, deptNew), UserContextHolder.getUser());
        }

        // 是否需要发送激活通知
        if (beforeUnEnabled) {
            notifyEnableUser(Application.getUserStore().getUser(enUser.getId()));
        }

        // Kill session
        if (enableNew != null && !enableNew) {
            Application.getSessionStore().killSession(user);
            log.warn("FORCE DESTROY USER SESSIONS : {}", enUser.getId());
        }
    }

    /**
     * @param user
     * @return
     */
    public boolean notifyEnableUser(User user) {
        // 未激活
        if (!user.isActive()) return false;

        // 登录过
        Object did = Application.createQueryNoFilter(
                "select logId from LoginLog where user = ?")
                .setParameter(1, user.getId())
                .unique();
        if (did != null) return false;

        // 站内信
        String content = Language.L("%s 你的账户已激活！现在你可以登录并使用系统。如有任何登录或使用问题，请与系统管理员联系。",
                user.getFullName());
        Application.getNotifications().send(MessageBuilder.createMessage(user.getId(), content));

        // 邮件
        if (SMSender.availableMail() && user.getEmail() != null) {
            String homeUrl = RebuildConfiguration.getHomeUrl();
            final String emailContent = Language.L("%s 你的账户已激活！现在你可以登录并使用系统。 [][] 登录地址 : [%s](%s) [][] 首次登录，建议你立即修改密码！如有任何登录或使用问题，请与系统管理员联系。",
                    user.getFullName(), homeUrl, homeUrl);
            String subject = Language.L("你的账户已激活");
            TransactionManual.registerAfterCommit(() -> SMSender.sendMailQuietly(user.getEmail(), subject, emailContent));
        }
        return true;
    }

    /**
     * 更新附加角色
     *
     * @param user
     * @param roleAppends
     * @return
     */
    protected boolean updateRoleAppends(ID user, ID[] roleAppends) {
        if (roleAppends == null) return false;

        Object[][] exists = Application.createQueryNoFilter(
                "select memberId,roleId from RoleMember where userId = ?")
                .setParameter(1, user)
                .array();
        if (exists.length == 0 && roleAppends.length == 0) {
            return false;
        }

        if (roleAppends.length == 0) {
            for (Object[] o : exists) {
                super.delete((ID) o[0]);
            }
            return true;
        }

        Map<ID, ID> role2members = new HashMap<>();
        for (Object[] o : exists) {
            role2members.put((ID) o[1], (ID) o[0]);
        }

        for (ID role : roleAppends) {
            if (role2members.remove(role) == null) {
                Record member = RecordBuilder.builder(EntityHelper.RoleMember)
                        .add("roleId", role)
                        .add("userId", user)
                        .build(SYSTEM_USER);
                super.create(member);
            }
        }

        for (ID old : role2members.values()) {
            super.delete(old);
        }
        return true;
    }

    /**
     * 新用户注册
     *
     * @param record
     * @return
     * @throws DataSpecificationException
     */
    public ID txSignUp(Record record) throws DataSpecificationException {
        if (!record.hasValue("password")) {
            record.setString("password", CodecUtils.randomCode(6) + "Rb!8");
        }
        if (!record.hasValue("isDisabled")) {
            record.setBoolean("isDisabled", Boolean.TRUE);
        }

        UserContextHolder.setUser(SYSTEM_USER);
        try {
            record = this.create(record, false);
        } finally {
            UserContextHolder.clearUser();
        }

        // 通知管理员
        ID newUserId = record.getPrimary();
        String viewUrl = AppUtils.getContextPath("/app/redirect?id=" + newUserId);
        String content = Language.L(
                "用户 @%s 提交了注册申请。请验证用户有效性后为其指定部门和角色，激活用户登录。如果这是一个无效的申请请忽略。",
                newUserId);
        content += String.format("[%s](%s)", Language.L("点击开始激活"), viewUrl);

        Message message = MessageBuilder.createMessage(ADMIN_USER, content, Message.TYPE_DEFAULT, newUserId);
        Application.getNotifications().send(message);

        return newUserId;
    }

    /**
     * 修改密码
     *
     * @param user
     * @param newPasswd
     * @throws DataSpecificationException
     */
    public void txChangePasswd(ID user, String newPasswd) throws DataSpecificationException {
        Record record = EntityHelper.forUpdate(user, SYSTEM_USER);
        record.setString("password", newPasswd);

        UserContextHolder.setUser(SYSTEM_USER);
        try {
            this.update(record);
        } finally {
            UserContextHolder.clearUser();
        }
    }

    /**
     * 密码过期时间（剩余天数）
     *
     * @param user
     * @return
     */
    public static Integer getPasswdExpiredDayLeft(ID user) {
        int ped = RebuildConfiguration.getInt(PasswordExpiredDays);
        if (ped > 0 && hasLogin(user)) {
            String key = PasswordExpiredDays.name() + user;
            String lastChanged = RebuildConfiguration.getCustomValue(key);
            if (StringUtils.isBlank(lastChanged)) {
                Object d = QueryHelper.queryFieldValue(user, EntityHelper.CreatedOn);
                lastChanged = CalendarUtils.getUTCDateFormat().format(d);
            }

            int pedLeft = -CalendarUtils.getDayLeft(CalendarUtils.parse(lastChanged));
            return ped - pedLeft;
        }
        return null;
    }

    /**
     * 检查用户是否使用过
     *
     * @param user
     * @return
     */
    public static boolean checkHasUsed(ID user) {
        // FIXME 仅检查是否登录过。严谨些还应该检查是否有其他业务数据
        return hasLogin(user);
    }

    /**
     * 是否登陆过
     *
     * @param user
     * @return
     */
    public static boolean hasLogin(ID user) {
        Object[] hasLogin = Application.createQueryNoFilter(
                "select user from LoginLog where user = ?")
                .setParameter(1, user)
                .unique();
        return hasLogin != null;
    }
}
