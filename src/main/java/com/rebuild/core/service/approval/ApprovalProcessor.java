/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.service.approval;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.ObjectUtils;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.cache.CacheTemplate;
import com.rebuild.core.configuration.ConfigurationException;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.general.EntityService;
import com.rebuild.core.service.general.GeneralEntityServiceContextHolder;
import com.rebuild.core.service.notification.MessageBuilder;
import com.rebuild.core.support.SetUser;
import com.rebuild.core.support.general.FieldValueHelper;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.springframework.util.Assert;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.rebuild.core.privileges.bizz.ZeroEntry.AllowRevokeApproval;

/**
 * 审批处理。此类是作为 ApprovalStepService 的辅助，因为有些逻辑放在 Service 中不合适
 *
 * @author devezhao
 * @since 2019/06/24
 */
@Slf4j
public class ApprovalProcessor extends SetUser {

    // 最大撤销次数
    private static final int MAX_REVOKED = 100;
    // 自主退回
    private static final String KEY_CANCEL38 = "PREV_APPROVER_BACKED";
    // 自由审批节点标识
    protected static final String KEY_FREE44 = "$FREE";

    final private ID recordId;

    // 如未传递，会在需要时根据 record 确定
    private ID approvalId;
    // 流程定义
    private FlowParser flowParser;
    // 相同审批人自动通过进行中（防止钩子重复触发）
    private boolean inAutoApprove46;

    /**
     * @param recordId
     */
    public ApprovalProcessor(ID recordId) {
        this(recordId, null);
    }

    /**
     * @param recordId
     * @param approvalId
     */
    public ApprovalProcessor(ID recordId, ID approvalId) {
        this.recordId = recordId;
        this.approvalId = approvalId;
    }

    /**
     * 1.提交
     *
     * @param selectNextUsers
     * @return
     * @throws ApprovalException
     */
    public boolean submit(JSONObject selectNextUsers) throws ApprovalException {
        final ApprovalState currentState = ApprovalHelper.getApprovalState(this.recordId);
        if (currentState == ApprovalState.PROCESSING || currentState == ApprovalState.APPROVED) {
            throw new ApprovalException(Language.L("无效审批状态 (%s)，请刷新后重试", currentState));
        }

        FlowNodeGroup nextNodes = getNextNodes(FlowNode.NODE_ROOT);
        if (!nextNodes.isValid()) {
            log.warn("No next-node be found");
            return false;
        }

        FlowNode nextApprovalNode = nextNodes.getApprovalNode();
        // 无审批节点（如节点全部自动跳过）时忽略自选审批人
        Set<ID> nextApprovers = nextApprovalNode == null
                ? Collections.emptySet()
                : nextNodes.getApproveUsers(this.getUser(), this.recordId, selectNextUsers);
        if (nextApprovers.isEmpty() && (nextApprovalNode != null || !nextNodes.hasSkippedNodes())) {
            log.warn("No any approvers special");
            return false;
        }

        Set<ID> ccUsers = nextNodes.getCcUsers(this.getUser(), this.recordId, selectNextUsers);
        Set<String> ccAccounts = nextNodes.getCcAccounts(this.recordId);

        Record recordOfMain = EntityHelper.forUpdate(this.recordId, this.getUser(), false);
        recordOfMain.setID(EntityHelper.ApprovalId, this.approvalId);
        recordOfMain.setInt(EntityHelper.ApprovalState, ApprovalState.PROCESSING.getState());
        if (nextApprovalNode == null) {
            recordOfMain.setNull(EntityHelper.ApprovalStepNode);
        } else {
            recordOfMain.setString(EntityHelper.ApprovalStepNode, nextApprovalNode.getNodeId());
        }
        Application.getBean(ApprovalStepService.class)
                .txSubmit(recordOfMain, ccUsers, ccAccounts, nextApprovers, nextNodes.getSkippedNodes());

        // 审批时共享
        Set<ID> ccs4share = nextNodes.getCcUsers4Share(this.getUser(), this.recordId, selectNextUsers);
        share2CcIfNeed(this.recordId, ccs4share);

        return true;
    }

    /**
     * 2.审批
     *
     * @param approver
     * @param state
     * @param remarks
     * @param selectNextUsers
     * @param addedData
     * @param checkUseGroup
     * @param rejectNode
     * @param batchMode
     * @param forceFinish 同意后完成，如果是会签，需要全部同意才行
     * @throws ApprovalException
     */
    public void approve(ID approver, ApprovalState state, Object[] remarks, JSONObject selectNextUsers, Record addedData, String checkUseGroup, String rejectNode, boolean batchMode, boolean forceFinish) throws ApprovalException {
        final ApprovalStatus status = checkApprovalState(ApprovalState.PROCESSING);

        final Object[] stepApprover = Application.createQueryNoFilter(
                "select stepId,state,node,approvalId,attrMore from RobotApprovalStep where recordId = ? and approver = ? and node = ? and isCanceled = 'F' and isWaiting = 'F' order by createdOn desc")
                .setParameter(1, this.recordId)
                .setParameter(2, approver)
                .setParameter(3, getCurrentNodeId(status))
                .unique();
        if (stepApprover == null || (Integer) stepApprover[1] != 1) {
            throw new ApprovalException(Language.L(stepApprover == null
                    ? Language.L("当前流程已经被其他人审批")
                    : Language.L("你已经审批过当前流程")));
        }

        this.approvalId = (ID) stepApprover[3];

        Record approvedStep = EntityHelper.forUpdate((ID) stepApprover[0], approver);
        approvedStep.setInt("state", state.getState());
        approvedStep.setDate("approvedTime", CalendarUtils.now());
        if (remarks != null) {
            if (StringUtils.isNotBlank((String) remarks[0])) {
                approvedStep.setString("remark", (String) remarks[0]);
            }
            // v4.2
            if (remarks.length > 1 && remarks[1] != null) {
                String remarkAttachments = remarks[1].toString();
                if (remarkAttachments.length() > 2) {  // `[]`
                    approvedStep.setString("remarkAttachments", remarkAttachments);
                }
            }
        }

        if (batchMode) {
            JSONObject attrMore = JSONUtils.wellFormat((String) stepApprover[4])
                    ? JSON.parseObject((String) stepApprover[4]) : new JSONObject();
            attrMore.put("batchMode", true);
            approvedStep.setString("attrMore", attrMore.toJSONString());
        }

        FlowNode currentNode = getFlowNode((String) stepApprover[2]);
        Assert.notNull(currentNode, "FlowNode is null");

        FlowNodeGroup nextNodes = getNextNodes((String) stepApprover[2]);
        Set<ID> nextApprovers = null;
        String nextNode = null;
        List<FlowNode> skippedNodes = state == ApprovalState.APPROVED && StringUtils.isBlank(rejectNode)
                ? nextNodes.getSkippedNodes() : Collections.emptyList();

        // 回退至节点
        if (state == ApprovalState.REJECTED && rejectNode != null) {
            if (getSkippedNodeIds().contains(rejectNode)) {
                throw new ApprovalException(Language.L("不能退回到无审批人自动通过的节点"));
            }
            nextNode = rejectNode;
            approvedStep.setInt("state", ApprovalState.BACKED.getState());
        }
        // 自由审批
        else if (state == ApprovalState.APPROVED && currentNode.freeApproval()) {
            skippedNodes = Collections.emptyList();
            nextApprovers = nextNodes.getApproveUsers(this.getUser(), this.recordId, selectNextUsers);
            nextApprovers.addAll(getSelfSelectedApprovers(currentNode));

            if (CollectionUtils.isNotEmpty(nextApprovers)) {
                nextNode = currentNode.getNodeId() + KEY_FREE44;
            }
        }
        // 是否最终
        else if (state == ApprovalState.APPROVED && !nextNodes.isLastStep()) {
            // 自选审批人
            nextApprovers = nextNodes.getApproveUsers(this.getUser(), this.recordId, selectNextUsers);
            nextApprovers.addAll(getSelfSelectedApprovers(nextNodes.getApprovalNode()));

            FlowNode nextApprovalNode = nextNodes.getApprovalNode();
            nextNode = nextApprovalNode != null ? nextApprovalNode.getNodeId() : null;

            // v4.3 同意并完成
            if (forceFinish && currentNode.allowFinish()) {
                nextApprovers = null;
                nextNode = null;
                skippedNodes = Collections.emptyList();
            } else {
                if (nextApprovers.isEmpty()) {
                    throw new ApprovalException(Language.L("下一流程无审批人可用，请联系管理员配置"));
                }
            }
        }

        Set<ID> ccUsers = nextNodes.getCcUsers(this.getUser(), this.recordId, selectNextUsers);
        Set<String> ccAccounts = nextNodes.getCcAccounts(this.recordId);

        Application.getBean(ApprovalStepService.class)
                .txApprove(approvedStep, currentNode.getSignMode(), ccUsers, ccAccounts, nextApprovers, nextNode,
                        addedData, checkUseGroup, skippedNodes);

        // 同意时共享
        if (state == ApprovalState.APPROVED) {
            Set<ID> ccs4share = nextNodes.getCcUsers4Share(this.getUser(), this.recordId, selectNextUsers);
            share2CcIfNeed(this.recordId, ccs4share);

            // 相同审批人自动通过
            autoApproveNextIfSame(approver, currentNode.getNodeId());
        }
    }

    /**
     * 相同审批人自动通过
     *
     * @param approver
     * @param fromNode 刚完成审批的节点
     * @see FlowNode#skipSameApprover()
     */
    private void autoApproveNextIfSame(ID approver, String fromNode) {
        if (this.inAutoApprove46) return;

        this.inAutoApprove46 = true;
        final ID keepUser = UserContextHolder.getUser(true);
        try {
            ApprovalStatus status = ApprovalHelper.getApprovalStatus(this.recordId);
            if (status.getCurrentState() != ApprovalState.PROCESSING) return;

            Set<ID> prevApprovers = getApprovedApprovers(status.getApprovalId(), fromNode);
            prevApprovers.add(approver);

            for (int i = 0; i < 10; i++) {
                if (status.getCurrentState() != ApprovalState.PROCESSING) break;

                String pendingNode = status.getCurrentStepNode();
                if (StringUtils.isBlank(pendingNode) || pendingNode.equals(fromNode)) break;

                // 注意：approve 只作用于记录上的单一当前节点，因此并行分支下其余分支不会被自动通过
                FlowNode flowNode = getFlowNode(pendingNode);
                if (flowNode == null) {
                    log.warn("Cannot auto-approve same-approver for [{}]: node [{}] not found in flow [{}]",
                            this.recordId, pendingNode, status.getApprovalId());
                    break;
                }
                if (!flowNode.skipSameApprover()) break;

                Object[][] pendingApprovers = Application.createQueryNoFilter(
                        "select approver from RobotApprovalStep" +
                                " where recordId = ? and approvalId = ? and node = ? and state = 1" +
                                " and isCanceled = 'F' and isBacked = 'F' and isWaiting = 'F'")
                        .setParameter(1, this.recordId)
                        .setParameter(2, status.getApprovalId())
                        .setParameter(3, pendingNode)
                        .array();

                Set<ID> sameApprovers = new HashSet<>();
                for (Object[] o : pendingApprovers) {
                    ID pendingUser = (ID) o[0];
                    if (prevApprovers.contains(pendingUser)) {
                        sameApprovers.add(pendingUser);
                    }
                }
                if (sameApprovers.isEmpty()) break;

                boolean nodeFinished = false;
                boolean failed = false;
                for (ID sameUser : sameApprovers) {
                    try {
                        ID keepSameUser = UserContextHolder.setUser(sameUser);
                        try {
                            Object[] remarks = new Object[]{Language.L("同审批人时自动通过")};
                            approve(sameUser, ApprovalState.APPROVED, remarks,
                                    null, null, null, null, false, false);
                        } finally {
                            UserContextHolder.clearUser(keepSameUser);
                        }
                    } catch (Exception ex) {
                        log.warn("Cannot auto-approve same-approver for [{}] on node {}",
                                this.recordId, pendingNode, ex);
                        failed = true;
                        break;
                    }

                    ApprovalStatus after = ApprovalHelper.getApprovalStatus(this.recordId);
                    if (after.getCurrentState() != ApprovalState.PROCESSING
                            || !pendingNode.equals(after.getCurrentStepNode())) {
                        nodeFinished = true;
                        break;
                    }
                }

                if (failed || !nodeFinished) break;

                status = ApprovalHelper.getApprovalStatus(this.recordId);
                if (status.getCurrentState() != ApprovalState.PROCESSING) break;
                fromNode = pendingNode;
                prevApprovers = getApprovedApprovers(status.getApprovalId(), pendingNode);
            }

        } finally {
            UserContextHolder.clearUser(keepUser);
            this.inAutoApprove46 = false;
        }
    }

    /**
     * @param approvalId
     * @param node
     * @return
     */
    private Set<ID> getApprovedApprovers(ID approvalId, String node) {
        Object[] lastNode = Application.createQueryNoFilter(
                "select nodeBatch from RobotApprovalStep" +
                        " where recordId = ? and approvalId = ? and node = ?" +
                        " and isCanceled = 'F' and isBacked = 'F' and isWaiting = 'F' order by createdOn desc")
                .setParameter(1, this.recordId)
                .setParameter(2, approvalId)
                .setParameter(3, node)
                .unique();
        String nodeBatch = lastNode == null || lastNode[0] == null ? null : (String) lastNode[0];

        String sql = "select approver from RobotApprovalStep" +
                " where recordId = ? and approvalId = ? and node = ? and state = ?" +
                " and isCanceled = 'F' and isBacked = 'F' and isWaiting = 'F'";
        Object[][] rows;
        if (StringUtils.isNotBlank(nodeBatch)) {
            rows = Application.createQueryNoFilter(sql + " and nodeBatch = ?")
                    .setParameter(1, this.recordId)
                    .setParameter(2, approvalId)
                    .setParameter(3, node)
                    .setParameter(4, ApprovalState.APPROVED.getState())
                    .setParameter(5, nodeBatch)
                    .array();
        } else {
            rows = Application.createQueryNoFilter(sql)
                    .setParameter(1, this.recordId)
                    .setParameter(2, approvalId)
                    .setParameter(3, node)
                    .setParameter(4, ApprovalState.APPROVED.getState())
                    .array();
        }

        Set<ID> approvers = new HashSet<>();
        for (Object[] o : rows) {
            approvers.add((ID) o[0]);
        }
        return approvers;
    }

    /**
     * 3.撤回
     *
     * @throws ApprovalException
     */
    public void cancel() throws ApprovalException {
        final ApprovalStatus status = checkApprovalState(ApprovalState.PROCESSING);
        this.approvalId = status.getApprovalId();
        // v4.1 提交后有审批了
        if (!"ROOT".equalsIgnoreCase(status.getPrevStepNode())) {
            FlowNode root = ApprovalHelper.getFlowNode(this.approvalId, FlowNode.NODE_ROOT);
            if (root != null && root.getDataMap().getBooleanValue("unallowCancel")) {
                if (Application.getPrivilegesManager().allow(getUser(), AllowRevokeApproval)) {
                    // 权限允许则可以
                } else {
                    // 提交人不允许
                    throw new ApprovalException(Language.L("你无权撤回审批"));
                }
            }
        }

        Application.getBean(ApprovalStepService.class).txCancel(
                this.recordId, status.getApprovalId(), getCurrentNodeId(status), false);
    }

    /**
     * 3. 由（上一步）审批人撤回
     *
     * @param approver
     * @throws ApprovalException
     */
    public void cancel38(ID approver) throws ApprovalException {
        ApprovalStatus status = checkApprovalState(ApprovalState.PROCESSING);
        this.approvalId = status.getApprovalId();

        String prevNode = status.getPrevStepNode();
        if (prevNode == null) throw new ApprovalException(Language.L("无效审批状态"));

        // 由当前审批人代理其退回
        ID proxyApprover = approver;
        JSONArray current = getCurrentStep(status);
        for (Object o : current) {
            JSONObject step = (JSONObject) o;
            proxyApprover = ID.valueOf(step.getString("approver"));
            break;
        }

        // BACKED
        String key = KEY_CANCEL38 + ":" + approver;
        approve(proxyApprover, ApprovalState.REJECTED, new Object[]{key}, null, null, null, prevNode, false, false);
    }

    /**
     * 2.1.催审
     *
     * @return -1=频率超限 5m
     */
    public int urge() {
        final ApprovalStatus status = checkApprovalState(ApprovalState.PROCESSING);
        this.approvalId = status.getApprovalId();

        final String sentKey = String.format("URGE:%s-%s", approvalId, recordId);
        if (Application.getCommonsCache().getx(sentKey) != null) return -1;

        int sent = 0;
        String entityLabel = EasyMetaFactory.getLabel(MetadataHelper.getEntity(recordId.getEntityCode()));

        JSONArray step = getCurrentStep(status);
        for (Object o : step) {
            JSONObject s = (JSONObject) o;
            if (s.getIntValue("state") != 1) continue;

            ID approver = ID.valueOf(s.getString("approver"));
            String urgeMsg = Language.L("有一条 %s 记录正在等待你审批，请尽快审批", entityLabel);
            Application.getNotifications().send(MessageBuilder.createApproval(approver, urgeMsg, recordId));
            sent++;
        }

        // 15m
        Application.getCommonsCache().putx(sentKey, CalendarUtils.now(), CacheTemplate.TS_MINTE * 15);
        return sent;
    }

    /**
     * 2.2.转审
     *
     * @param approver
     * @param toUser
     * @param remarks
     */
    public void referral(ID approver, ID toUser, Object[] remarks) {
        final Object[] stepApprover = findProcessingStepApprover(approver);
        if (toUser.equals(stepApprover[2])) {
            throw new ApprovalException(Language.L("不能转审给自己"));
        }

        Object[] instepApprover = Application.createQueryNoFilter(
                "select state from RobotApprovalStep where recordId = ? and approvalId = ? and node = ? and approver = ? and isCanceled = 'F'")
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, getCurrentNodeId(null))
                .setParameter(4, toUser)
                .unique();
        if (instepApprover != null) {
            throw new ApprovalException(Language.L("审批人已在当前审批步骤中"));
        }

        Application.getBean(ApprovalStepService.class).txReferral((ID) stepApprover[0], toUser, remarks);
    }

    /**
     * 2.3.加签
     *
     * @param approver
     * @param toUsers
     * @param remarks
     */
    public void countersign(ID approver, ID[] toUsers, Object[] remarks) {
        final Object[] stepApprover = findProcessingStepApprover(approver);
        Application.getBean(ApprovalStepService.class).txCountersign((ID) stepApprover[0], toUsers, remarks);
    }

    /**
     * 3.撤销（管理员）
     *
     * @throws ApprovalException
     */
    public void revoke() throws ApprovalException {
        final ApprovalStatus status = checkApprovalState(ApprovalState.APPROVED);

        Object[] count = Application.createQueryNoFilter(
                "select count(stepId) from RobotApprovalStep where recordId = ? and state = ?")
                .setParameter(1, this.recordId)
                .setParameter(2, ApprovalState.REVOKED.getState())
                .unique();
        if (ObjectUtils.toInt(count[0]) >= MAX_REVOKED) {
            throw new ApprovalException(Language.L("记录撤销次数已达 %d 次，不能再次撤销", MAX_REVOKED));
        }

        Application.getBean(ApprovalStepService.class).txCancel(
                this.recordId, status.getApprovalId(), getCurrentNodeId(status), true);
    }

    /**
     * @return
     */
    public FlowNode getCurrentNode() {
        return getFlowNode(getCurrentNodeId(null));
    }

    /**
     * @return
     * @see #getNextNode(String)
     */
    protected FlowNode getNextNode() {
        return getNextNode(getCurrentNodeId(null));
    }

    /**
     * 获取下一节点
     *
     * @param currentNode
     * @return
     */
    protected FlowNode getNextNode(String currentNode) {
        Assert.notNull(currentNode, "[currentNode] cannot be null");

        List<FlowNode> nextNodes = getFlowParser().getNextNodes(currentNode);
        if (nextNodes.isEmpty()) return null;

        FlowNode firstNode = nextNodes.get(0);
        if (!FlowNode.TYPE_BRANCH.equals(firstNode.getType())) {
            return firstNode;
        }

        int bLength = nextNodes.size();
        for (FlowNode node : nextNodes) {
            // 匹配最后一个分支
            if (--bLength == 0) {
                return getNextNode(node.getNodeId());
            }

            FlowBranch branch = (FlowBranch) node;
            if (branch.matches(recordId)) {
                return getNextNode(branch.getNodeId());
            }
        }
        return null;
    }

    /**
     * @return
     * @see #getNextNodes(String)
     */
    public FlowNodeGroup getNextNodes() {
        return getNextNodes(getCurrentNodeId(null));
    }

    /**
     * 获取下一组节点。遇到审批人节点则终止，在审批节点前有抄送节点也会返回
     *
     * @param currentNode
     * @return
     */
    protected FlowNodeGroup getNextNodes(String currentNode) {
        Assert.notNull(currentNode, "[currentNode] cannot be null");

        FlowNodeGroup nodes = new FlowNodeGroup();
        FlowNode next = null;
        while (true) {
            next = getNextNode(next != null ? next.getNodeId() : currentNode);
            if (next == null) {
                break;
            }

            boolean isApprover = FlowNode.TYPE_APPROVER.equals(next.getType());
            if (isApprover
                    && next.skipNoApprover()
                    && !next.freeApproval()
                    && next.getSpecUsers(getUser(), this.recordId).isEmpty()) {
                log.info("Skip approval node with no approvers : {} @ {}", next.getNodeId(), this.recordId);
                nodes.addSkippedNode(next);
                continue;
            }

            nodes.addNode(next);
            if (isApprover) {
                break;
            }
        }
        return nodes;
    }

    /**
     * 获取当前审批节点 ID
     *
     * @param useStatus
     * @return
     */
    private String getCurrentNodeId(ApprovalStatus useStatus) {
        if (useStatus == null) useStatus = ApprovalHelper.getApprovalStatus(this.recordId);

        String currentNode = useStatus.getCurrentStepNode();
        if (StringUtils.isBlank(currentNode)
                || useStatus.getCurrentState().getState() >= ApprovalState.REJECTED.getState()) {
            currentNode = FlowNode.NODE_ROOT;
        }
        return currentNode;
    }

    /**
     * @return
     */
    private FlowParser getFlowParser() {
        Assert.notNull(approvalId, "[approval] cannot be null");
        if (flowParser != null) {
            return flowParser;
        }

        FlowDefinition flowDefinition = RobotApprovalManager.instance.getFlowDefinition(
                MetadataHelper.getEntity(this.recordId.getEntityCode()), this.approvalId);
        flowParser = flowDefinition.createFlowParser();
        return flowParser;
    }

    /**
     * @param nodeNo
     * @return
     */
    private FlowNode getFlowNode(String nodeNo) {
        try {
            return getFlowParser().getNode(nodeNo);
        } catch (ApprovalException | ConfigurationException ex) {
            log.debug("Cannot parse node : {} with {}", nodeNo, approvalId, ex);
        }
        return null;
    }

    /**
     * 获取当前审批步骤
     *
     * @param useStatus
     * @return returns [S, S]
     */
    public JSONArray getCurrentStep(ApprovalStatus useStatus) {
        if (useStatus == null) useStatus = ApprovalHelper.getApprovalStatus(this.recordId);

        final String currentNode = useStatus.getCurrentStepNode();

        // 1.哪个批次
        String sql = "select nodeBatch from RobotApprovalStep" +
                " where recordId = ? and approvalId = ? and node = ? and isCanceled = 'F' and isBacked = 'F' and isWaiting = 'F' order by createdOn desc";
        Object[] lastNode = Application.createQueryNoFilter(sql)
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, currentNode)
                .unique();
        String nodeBatch = lastNode == null || lastNode[0] == null ? null : (String) lastNode[0];

        // 2.同一批次的
        sql = "select approver,state,remark,approvedTime,createdOn from RobotApprovalStep"
                + " where recordId = ? and approvalId = ? and node = ? and isCanceled = 'F' and isBacked = 'F'";
        if (StringUtils.isNotBlank(nodeBatch)) sql += " and nodeBatch = '" + nodeBatch + "'";

        Object[][] array = Application.createQueryNoFilter(sql)
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, currentNode)
                .array();

        FlowNode flowNode = getFlowNode(currentNode);
        JSONArray steps = new JSONArray();
        for (Object[] o : array) {
            steps.add(this.formatStep(o, flowNode == null ? null : flowNode.getSignMode()));
        }
        return steps;
    }

    /**
     * 获取已审批节点
     *
     * @param allHis 包括历史审批
     * @return returns [ [S,S], [S], [SSS], [S] ]
     */
    public JSONArray getWorkedSteps(final boolean allHis) {
        final ApprovalStatus status = ApprovalHelper.getApprovalStatus(this.recordId);
        this.approvalId = status.getApprovalId();

        String sql = "select approver,state,remark,approvedTime,createdOn,createdBy,node,prevNode,nodeBatch,ccUsers,ccAccounts,attrMore,approvalId,isBacked,remarkAttachments,stepId from RobotApprovalStep" +
                " where recordId = ? and isWaiting = 'F' and isCanceled = 'F' order by createdOn, stepId";
        if (allHis) sql = sql.replace("and isCanceled = 'F' ", "");
        Object[][] array = Application.createQueryNoFilter(sql)
                .setParameter(1, this.recordId)
                .array();
        if (array.length == 0) return JSONUtils.EMPTY_ARRAY;
        if (!allHis) return getWorkedSteps1Batch(array, status);

        JSONArray batchArray = new JSONArray();
        List<Object[]> batch = new ArrayList<>();
        for (Object[] o : array) {
            String node = (String) o[6];
            batch.add(o);

            int state = (Integer) o[1];
            boolean isBacked = (Boolean) o[13];

            // 新批次:当撤销/撤回/驳回
            if (FlowNode.NODE_REVOKED.equals(node)
                    || (FlowNode.NODE_CANCELED.equals(node) && !isBacked)
                    || (state == ApprovalState.REJECTED.getState())) {
                ID lastApprovalId = (ID) o[12];
                if (lastApprovalId == null) continue;  // 流程删除了

                String bLastApprovalName = FieldValueHelper.getLabelNotry(lastApprovalId);
                ApprovalStatus bLastStatus = new ApprovalStatus(
                        lastApprovalId, bLastApprovalName, ApprovalState.REVOKED.getState(), (String) o[6], this.recordId);

                this.approvalId = lastApprovalId;
                this.flowParser = null;
                batchArray.addAll(getWorkedSteps1Batch(batch.toArray(new Object[0][]), bLastStatus));
                batch.clear();
            }
        }

        // current
        this.approvalId = status.getApprovalId();
        this.flowParser = null;
        if (!batch.isEmpty()) {
            batchArray.addAll(getWorkedSteps1Batch(batch.toArray(new Object[0][]), status));
        }

        return batchArray;
    }

    private JSONArray getWorkedSteps1Batch(Object[][] array, ApprovalStatus status) {
        Object[] firstStep = null;
        Map<String, List<Object[]>> stepBatchMap = new LinkedHashMap<>();
        for (Object[] o : array) {
            String prevNode = (String) o[7];
            if (firstStep == null && FlowNode.NODE_ROOT.equals(prevNode)) {
                firstStep = o;
            }

            String batch = StringUtils.defaultString((String) o[8], prevNode);
            List<Object[]> stepGroup = stepBatchMap.computeIfAbsent(batch, k -> new ArrayList<>());
            stepGroup.add(o);
        }
        if (firstStep == null) {
            throw new ConfigurationException(Language.L("无效审批记录 (%s)", this.recordId));
        }

        List<Map.Entry<String, List<Object[]>>> batchEntries = new ArrayList<>(stepBatchMap.entrySet());
        batchEntries.sort((o1, o2) -> {
            Date t1 = (Date) o1.getValue().get(0)[4];
            Date t2 = (Date) o2.getValue().get(0)[4];
            int compare = t1.compareTo(t2);
            if (compare != 0) return compare;

            // 同秒内按批次号排序；无批次号的（撤回/撤销等）排后
            int i1 = ApprovalStepService.getBatchIndex(o1.getKey());
            int i2 = ApprovalStepService.getBatchIndex(o2.getKey());
            return Integer.compare(i1 < 0 ? Integer.MAX_VALUE : i1, i2 < 0 ? Integer.MAX_VALUE : i2);
        });

        JSONArray steps = new JSONArray();
        JSONObject submitStep = JSONUtils.toJSONObject(
                new String[]{"submitter", "submitterName", "createdOn", "approvalId", "approvalName", "approvalState"},
                new Object[]{firstStep[5],
                        UserHelper.getName((ID) firstStep[5]),
                        CalendarUtils.getUTCDateTimeFormat().format(firstStep[4]),
                        status.getApprovalId(), status.getApprovalName(), status.getCurrentState().getState()});
        steps.add(submitStep);

        int nodeIndex = 0;
        Date prevNodeTime = (Date) firstStep[4];  // 提交时间
        Map<String, String> nodeIndexNames = new HashMap<>();
        for (Map.Entry<String, List<Object[]>> e : batchEntries) {
            nodeIndex++;
            List<Object[]> batch = e.getValue();

            // 按审批时间排序
            if (batch.size() > 1) {
                batch.sort((o1, o2) -> {
                    Date t1 = (Date) (o1[3] == null ? o1[4] : o1[3]);
                    Date t2 = (Date) (o2[3] == null ? o2[4] : o2[3]);
                    return t1.compareTo(t2);
                });
            }

            String nodeNo = (String) batch.get(0)[6];
            FlowNode flowNode = null;
            if (FlowNode.NODE_REVOKED.equals(nodeNo) || FlowNode.NODE_CANCELED.equals(nodeNo)
                    || FlowNode.NODE_AUTOAPPROVAL.equals(nodeNo)) {
                // 特殊节点
            } else {
                flowNode = getFlowNode(nodeNo);
            }

            JSONArray step = new JSONArray();
            // be:3.9.4 或签节点已审批，未审批的无需显示时长
            boolean state1ShowDruation = true;
            if (batch.size() > 1) {
                for (Object[] o : batch) {
                    int state = (Integer) o[1];
                    if (state == ApprovalState.APPROVED.getState()) {
                        state1ShowDruation = false;
                        break;
                    }
                }
            }
            for (Object[] o : batch) {
                JSONObject attrMore = null;
                if (o.length > 11 && o[11] != null) {
                    String attrMoreJson = o[11].toString();
                    if (JSONUtils.wellFormat(attrMoreJson)) attrMore = JSON.parseObject(attrMoreJson);
                }

                String signMode = attrMore == null ? null : attrMore.getString("signMode");
                if (StringUtils.isBlank(signMode)) {
                    signMode = flowNode == null ? FlowNode.SIGN_OR : flowNode.getSignMode();
                }
                JSONObject s = formatStep(o, signMode);

                if (FlowNode.NODE_AUTOAPPROVAL.equals(nodeNo)) {
                    // No name
                } else if (FlowNode.NODE_REVOKED.equals(nodeNo)) {
                    String nodeName = Language.L("撤销");
                    s.put("nodeName", nodeName);
                } else if (FlowNode.NODE_CANCELED.equals(nodeNo)) {
                    String nodeName = Language.L("撤回");
                    s.put("nodeName", nodeName);
                } else {
                    String nodeName = attrMore == null ? null : attrMore.getString("nodeName");
                    if (StringUtils.isBlank(nodeName)) {
                        nodeName = flowNode == null ? null : flowNode.getNodeName();
                    }
                    if (StringUtils.isBlank(nodeName)) {
                        nodeName = nodeIndexNames.get(nodeNo);
                        if (StringUtils.isBlank(nodeName)) {
                            nodeName = Language.L("审批人") + "#" + nodeIndex;
                            nodeIndexNames.put(nodeNo, nodeName);
                        }
                    }
                    s.put("nodeName", nodeName);

                    int state = s.getIntValue("state");
                    if (state == ApprovalState.DRAFT.getState()
                            && (status.getCurrentState() == ApprovalState.REVOKED || status.getCurrentState() == ApprovalState.CANCELED)) {
                        // 无需显示
                    } else {
                        if (state == ApprovalState.DRAFT.getState() && !state1ShowDruation) {
                            // 无需显示
                        } else {
                            Date nodeTime = (Date) (o[3] == null ? CalendarUtils.now() : o[3]);
                            long druation = (nodeTime.getTime() - prevNodeTime.getTime()) / 1000;
                            s.put("druation", druation);
                        }
                    }
                }

                // v3.8
                String remark = s.getString("remark");
                if (remark != null && remark.startsWith(KEY_CANCEL38 + ":")) {
                    ID realApprover = ID.valueOf(remark.split(":")[1]);
                    s.put("remark", KEY_CANCEL38);
                    s.put("approver", realApprover);
                    s.put("approverName", UserHelper.getName(realApprover));
                }

                s.put("node", nodeNo);
                step.add(s);
            }
            steps.add(step);

            Object[] lastNode = batch.get(batch.size() - 1);
            prevNodeTime = (Date) (lastNode[3] == null ? lastNode[4] : lastNode[3]);
        }

        return steps;
    }

    private JSONObject formatStep(Object[] step, String signMode) {
        ID approver = (ID) step[0];
        JSONObject s = JSONUtils.toJSONObject(
                new String[]{"approver", "approverName", "state", "remark", "approvedTime", "createdOn", "signMode"},
                new Object[]{
                        approver, UserHelper.getNameNotry(approver),
                        step[1], step[2],
                        step[3] == null ? null : CalendarUtils.getUTCDateTimeFormat().format(step[3]),
                        CalendarUtils.getUTCDateTimeFormat().format(step[4]), signMode });

        if (step.length > 9 && step[9] != null) {
            List<String> names = new ArrayList<>();
            for (ID u : (ID[]) step[9]) names.add(UserHelper.getNameNotry(u));
            s.put("ccUsers", names);
        }
        if (step.length > 10 && step[10] != null) {
            List<String> mobileOrEmails = new ArrayList<>();
            Collections.addAll(mobileOrEmails, step[10].toString().split(","));
            s.put("ccAccounts", mobileOrEmails);
        }
        if (step.length > 11 && step[11] != null) {
            JSONObject attrMored = JSONArray.parseObject((String) step[11]);
            // 转审
            String referralFrom = attrMored.getString("referralFrom");
            s.put("referralFrom", ID.isId(referralFrom) ? UserHelper.getName(ID.valueOf(referralFrom)) : null);
            s.put("referralRemark", attrMored.getString("referralRemark"));
            JSONArray referralAttachments = attrMored.getJSONArray("referralAttachments");
            if (CollectionUtils.isNotEmpty(referralAttachments)) s.put("referralAttachments", referralAttachments);
            // 加签
            String countersignFrom = attrMored.getString("countersignFrom");
            s.put("countersignFrom", ID.isId(countersignFrom) ? UserHelper.getName(ID.valueOf(countersignFrom)) : null);
            s.put("countersignRemark", attrMored.getString("countersignRemark"));
            JSONArray countersignAttachments = attrMored.getJSONArray("countersignAttachments");
            if (CollectionUtils.isNotEmpty(countersignAttachments)) s.put("countersignAttachments", countersignAttachments);
            // 批量
            String batchMode = attrMored.getString("batchMode");
            s.put("batchMode", batchMode != null);
        }
        if (step.length > 14) {
            if (step[14] != null) s.put("remarkAttachments", JSON.parse((String) step[14]));
        }

        return s;
    }

    /**
     * 获取可回退节点
     *
     * @return
     */
    public JSONArray getBackSteps() {
        ApprovalStatus status = ApprovalHelper.getApprovalStatus(this.recordId);
        this.approvalId = status.getApprovalId();

        String currentNode = getCurrentNodeId(status);
        if (FlowNode.NODE_ROOT.equals(currentNode)) return JSONUtils.EMPTY_ARRAY;

        FlowParser flowParser = getFlowParser();
        Set<String> skippedNodeIds = getSkippedNodeIds();
        LinkedList<String[]> backedNodes = new LinkedList<>();
        while (currentNode != null) {
            FlowNode node = flowParser.getNode(currentNode);
            if (FlowNode.TYPE_APPROVER.equals(node.getType()) && !skippedNodeIds.contains(node.getNodeId())) {
                backedNodes.addFirst(new String[]{node.getNodeId(), node.getNodeName()});
            }

            currentNode = node.prevNodes;
            // 有多个节点（分支），取最近的那个
            if (currentNode.contains("|")) {
                String[] nodes = currentNode.split("\\|");
                String recNodeSql = String.format(
                        "select node from RobotApprovalStep where recordId = ? and isCanceled = 'F' and state = ?" +
                                " and node in ('%s') order by createdOn desc", StringUtils.join(nodes, "','"));
                Object[] recNode = Application.createQueryNoFilter(recNodeSql)
                        .setParameter(1, this.recordId)
                        .setParameter(2, ApprovalState.APPROVED.getState())
                        .unique();

                currentNode = recNode == null ? nodes[0] : (String) recNode[0];
            }

            if (FlowNode.NODE_ROOT.equals(currentNode)) currentNode = null;
        }
        if (backedNodes.size() < 2) return JSONUtils.EMPTY_ARRAY;

        // 移除当前步骤
        backedNodes.removeLast();

        JSONArray res = new JSONArray();
        int nodeIndex = 0;
        for (String[] s : backedNodes) {
            nodeIndex++;
            if (StringUtils.isBlank(s[1])) s[1] = Language.L("审批人") + "#" + nodeIndex;
            res.add(JSONUtils.toJSONObject(new String[]{"node", "nodeName"}, s ));
        }
        return res;
    }

    /**
     * 获取上一步审批用户
     *
     * @return
     */
    public Set<ID> getPrevApprovedUsers() {
        ApprovalStatus status = ApprovalHelper.getApprovalStatus(this.recordId);
        String prevNode = status.getPrevStepNode();
        if (prevNode == null) return Collections.emptySet();

        String sql = "select approver,stepId from RobotApprovalStep " +
                "where recordId = ? and approvalId = ? and node = ? and isCanceled = 'F' and state = 10 and isBacked = 'F'";
        Object[][] prevNodeApprovers = Application.getQueryFactory().createQueryNoFilter(sql)
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, prevNode)
                .array();
        if (prevNodeApprovers.length == 0) return Collections.emptySet();

        Set<ID> approvedUsers = new HashSet<>();
        for (Object[] o : prevNodeApprovers) approvedUsers.add((ID) o[0]);
        return approvedUsers;
    }

    /**
     * 获取自选的审批人
     *
     * @param approvalNode
     * @return
     */
    public Set<ID> getSelfSelectedApprovers(FlowNode approvalNode) {
        if (approvalNode == null) return Collections.emptySet();

        Object[][] array = Application.createQueryNoFilter(
                "select approver from RobotApprovalStep where recordId = ? and approvalId = ? and node = ? and isWaiting = 'T' and isCanceled = 'F'")
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, approvalNode.getNodeId())
                .array();

        Set<ID> set = new HashSet<>();
        for (Object[] o : array) {
            set.add((ID) o[0]);
        }
        return set;
    }

    /**
     * 共享给抄送人。注意非主事物
     *
     * @param recordId
     * @param shareTo
     */
    protected static void share2CcIfNeed(ID recordId, Set<ID> shareTo) {
        if (!CommonsUtils.hasLength(shareTo)) return;

        final EntityService es = Application.getEntityService(recordId.getEntityCode());
        for (ID user : shareTo) {
            if (!Application.getPrivilegesManager().allowRead(user, recordId)) {
                GeneralEntityServiceContextHolder.setSkipGuard(recordId);
                try {
                    es.share(recordId, user, null);
                } finally {
                    GeneralEntityServiceContextHolder.isSkipGuardOnce();
                }
            }
        }
    }

    private Set<String> getSkippedNodeIds() {
        Object[][] array = Application.createQueryNoFilter(
                "select node from RobotApprovalStep where recordId = ? and approvalId = ? and approver = ? and state = ? and isCanceled = 'F'")
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, UserService.SYSTEM_USER)
                .setParameter(4, ApprovalState.APPROVED.getState())
                .array();
        Set<String> nodes = new HashSet<>();
        for (Object[] o : array) {
            nodes.add((String) o[0]);
        }
        return nodes;
    }

    private ApprovalStatus checkApprovalState(ApprovalState mustbe) {
        final ApprovalStatus status = ApprovalHelper.getApprovalStatus(this.recordId);
        if (status.getCurrentState() != mustbe) {
            throw new ApprovalException(Language.L("无效审批状态 (%s)，请刷新后重试", status.getCurrentState()));
        }
        return status;
    }

    private Object[] findProcessingStepApprover(ID approver) {
        final ApprovalStatus status = checkApprovalState(ApprovalState.PROCESSING);
        this.approvalId = status.getApprovalId();

        String currentNodeId = getCurrentNodeId(status);
        Object[] stepApprover = Application.createQueryNoFilter(
                "select stepId,state,approver from RobotApprovalStep where recordId = ? and approvalId = ? and node = ? and approver = ? and isCanceled = 'F'")
                .setParameter(1, this.recordId)
                .setParameter(2, this.approvalId)
                .setParameter(3, currentNodeId)
                .setParameter(4, approver)
                .unique();

        if (stepApprover == null || (int) stepApprover[1] != 1) {
            throw new ApprovalException(Language.L(stepApprover == null
                    ? Language.L("当前流程已经被其他人审批")
                    : Language.L("你已经审批过当前流程")));
        }
        return stepApprover;
    }
}
