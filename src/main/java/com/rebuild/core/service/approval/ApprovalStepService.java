/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.service.approval;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.RegexUtils;
import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.PersistManagerFactory;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.configuration.ConfigurationException;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.privileges.OperationDeniedException;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.privileges.bizz.InternalPermission;
import com.rebuild.core.service.BaseService;
import com.rebuild.core.service.DataSpecificationNoRollbackException;
import com.rebuild.core.service.TransactionManual;
import com.rebuild.core.service.general.GeneralEntityServiceContextHolder;
import com.rebuild.core.service.general.OperatingContext;
import com.rebuild.core.service.notification.MessageBuilder;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.service.trigger.RobotTriggerManager;
import com.rebuild.core.service.trigger.RobotTriggerManual;
import com.rebuild.core.service.trigger.RobotTriggerObserver;
import com.rebuild.core.service.trigger.TriggerAction;
import com.rebuild.core.service.trigger.TriggerWhen;
import com.rebuild.core.support.CommandArgs;
import com.rebuild.core.support.RbvFunction;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.integration.SMSender;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.rebuild.core.privileges.bizz.ZeroEntry.AllowRevokeApproval;
import static com.rebuild.core.service.approval.ApprovalHub.TYPE_COUNTERSIGN;
import static com.rebuild.core.service.approval.ApprovalHub.TYPE_REFERRAL;
import static com.rebuild.core.service.approval.ApprovalProcessor.KEY_FREE44;

/**
 * 审批流程。此类所有方法不应直接调用，而是通过 ApprovalProcessor 封装类
 * <p>
 * isWaiting - 因为会签的关系还不能进入下一步审批，因此需要等待。待会签完毕，此值将更新为 true
 * isCanceled - 是否作废。例如或签中，一人同意其他即作废
 *
 * @author devezhao
 * @since 07/11/2019
 */
@Slf4j
@Service
public class ApprovalStepService extends BaseService {

    /**
     * 虚拟审批
     */
    public static final ID APPROVAL_NOID = EntityHelper.newUnsavedId(28);

    protected ApprovalStepService(PersistManagerFactory aPMFactory) {
        super(aPMFactory);
    }

    @Override
    public int getEntityCode() {
        return EntityHelper.RobotApprovalStep;
    }

    /**
     * @param recordOfMain
     * @param ccUsers
     * @param ccAccounts
     * @param nextApprovers
     * @param skippedNodes
     */
    public void txSubmit(Record recordOfMain, Set<ID> ccUsers, Set<String> ccAccounts, Set<ID> nextApprovers, List<FlowNode> skippedNodes) {
        final ID submitter = recordOfMain.getEditor();
        final ID recordId = recordOfMain.getPrimary();
        final ID approvalId = recordOfMain.getID(EntityHelper.ApprovalId);
        if (skippedNodes == null) skippedNodes = Collections.emptyList();

        // 无审批节点（如节点全部自动跳过）时忽略审批人，避免写入空的 node
        if (recordOfMain.getString(EntityHelper.ApprovalStepNode) == null && !nextApprovers.isEmpty()) {
            nextApprovers = Collections.emptySet();
        }

        // 使用新流程，作废之前的步骤
        cancelAliveSteps(recordId, null, null, null, false);

        final boolean autoApproved = nextApprovers.isEmpty() && !skippedNodes.isEmpty();
        setApprovalLastX(recordOfMain, autoApproved ? UserService.SYSTEM_USER : null,
                autoApproved ? Language.L("无审批人时自动通过") : null);
        setApprovalStepX37(recordOfMain, nextApprovers.isEmpty() ? null : nextApprovers);
        if (recordOfMain.getEntity().containsField(EntityHelper.ApprovalSubmitUser)) {
            recordOfMain.setID(EntityHelper.ApprovalSubmitUser, submitter);
        }
        if (recordOfMain.getEntity().containsField(EntityHelper.ApprovalSubmitTime)) {
            recordOfMain.setDate(EntityHelper.ApprovalSubmitTime, CalendarUtils.now());
        }
        super.update(recordOfMain);

        List<ID> skippedStepIds = createSkippedSteps(recordId, approvalId, skippedNodes, submitter, FlowNode.NODE_ROOT);

        final String approveMsg = ApprovalHelper.buildApproveMsg(recordOfMain.getEntity());

        List<ID> steps = new ArrayList<>();
        if (!nextApprovers.isEmpty()) {
            FlowNode nextNodeMeta = ApprovalHelper.getFlowNode(approvalId, recordOfMain.getString(EntityHelper.ApprovalStepNode));
            Record step = EntityHelper.forNew(EntityHelper.RobotApprovalStep, submitter);
            step.setID("recordId", recordId);
            step.setID("approvalId", approvalId);
            step.setString("node", recordOfMain.getString(EntityHelper.ApprovalStepNode));
            step.setString("prevNode", FlowNode.NODE_ROOT);
            step.setString("nodeBatch", getBatchNo(recordId, approvalId, FlowNode.NODE_ROOT));
            putNodeSnapshot(step, nextNodeMeta);
            for (ID approver : nextApprovers) {
                Record c = step.clone();
                c.setID("approver", approver);
                super.create(c);
                steps.add(c.getPrimary());

                sendNotification(approver, approveMsg, recordId);
            }

            ApprovalHub.instance.awareSubmit(submitter, steps, ccUsers);
        } else if (autoApproved && !skippedStepIds.isEmpty()) {
            // 提交即通过也需写入审批中心
            ApprovalHub.instance.awareAutoApproved(submitter, skippedStepIds.get(0), ccUsers);
        }

        // 抄送
        String ccMsg = Language.L("@%s 提交了一条 %s 审批，请知悉",
                submitter, EasyMetaFactory.getLabel(recordOfMain.getEntity()));
        sendCcMsgs(recordId, ccMsg, ccUsers, ccAccounts);

        // see #getSubmitter
        String ckey = "ApprovalSubmitter" + recordId + approvalId;
        Application.getCommonsCache().evict(ckey);

        execTriggersWhenSR(recordOfMain, TriggerWhen.SUBMIT);

        // 全部节点无审批人，自动通过
        if (autoApproved) {
            String approvedMsg = Language.L("你提交的 %s 已审批通过", EasyMetaFactory.getLabel(recordOfMain.getEntity()));
            sendNotification(submitter, approvedMsg, recordId);
            Application.getEntityService(recordId.getEntityCode()).approve(recordId, ApprovalState.APPROVED, submitter);
        }

        this.execSopSteps38(recordOfMain);
    }

    private List<ID> createSkippedSteps(ID recordId, ID approvalId, List<FlowNode> skippedNodes, ID operator, String prevNode) {
        List<ID> stepIds = new ArrayList<>();
        if (skippedNodes.isEmpty()) return stepIds;

        FlowNode first = skippedNodes.get(0);
        String batchNo = getBatchNo(recordId, approvalId, first.getNodeId());
        int batchIndex = getBatchIndex(batchNo);
        for (int i = 0; i < skippedNodes.size(); i++) {
            FlowNode skipped = skippedNodes.get(i);
            if (i > 0) {
                batchNo = String.format("%s-%d", skipped.getNodeId(), ++batchIndex);
            }
            stepIds.add(createSkippedStep(recordId, approvalId, skipped, operator, prevNode, batchNo));
            prevNode = skipped.getNodeId();
        }
        return stepIds;
    }

    private ID createSkippedStep(ID recordId, ID approvalId, FlowNode skippedNode, ID operator, String prevNode, String nodeBatch) {
        Record step = EntityHelper.forNew(EntityHelper.RobotApprovalStep, operator);
        step.setID("recordId", recordId);
        step.setID("approvalId", approvalId);
        step.setString("node", skippedNode.getNodeId());
        step.setID("approver", UserService.SYSTEM_USER);
        step.setInt("state", ApprovalState.APPROVED.getState());
        step.setDate("approvedTime", CalendarUtils.now());
        step.setString("remark", Language.L("无审批人时自动通过"));
        step.setString("prevNode", prevNode);
        step.setString("nodeBatch", nodeBatch);
        putNodeSnapshot(step, skippedNode);
        return super.create(step).getPrimary();
    }

    private static void putNodeSnapshot(Record step, FlowNode node) {
        if (node == null) return;
        JSONObject snapshot = new JSONObject();
        putNodeSnapshot(snapshot, node);
        step.setString("attrMore", snapshot.toJSONString());
    }

    private static void putNodeSnapshot(JSONObject attrMore, FlowNode node) {
        if (node == null) return;
        attrMore.put("signMode", node.getSignMode());
        if (StringUtils.isNotBlank(node.getNodeName())) {
            attrMore.put("nodeName", node.getNodeName());
        }
    }

    /**
     * 审批/驳回
     * @param stepRecord
     * @param signMode
     * @param ccUsers
     * @param ccAccounts
     * @param nextApprovers [驳回时无需]
     * @param nextNode 下一节点或回退节点
     * @param addedData [驳回时无需]
     * @param checkUseGroup [驳回时无需]
     * @param skippedNodes
     */
    public void txApprove(Record stepRecord, String signMode, Set<ID> ccUsers, Set<String> ccAccounts, Set<ID> nextApprovers, String nextNode, Record addedData, String checkUseGroup, List<FlowNode> skippedNodes) {
        if (skippedNodes == null) skippedNodes = Collections.emptyList();

        // 审批时更新主记录。驳回时不会/不要传这个值
        if (addedData != null) {
            GeneralEntityServiceContextHolder.setAllowForceUpdate(addedData.getPrimary());
            try {
                Application.getEntityService(addedData.getEntity().getEntityCode()).createOrUpdate(addedData);
            } finally {
                GeneralEntityServiceContextHolder.isAllowForceUpdate(true);
            }

            // 检查数据修改后的步骤对不对 GitHub#208
            if (checkUseGroup != null) {
                Object[] stepObject = Application.createQueryNoFilter(
                        "select recordId,approvalId from RobotApprovalStep where stepId = ?")
                        .setParameter(1, stepRecord.getPrimary())
                        .unique();

                ApprovalProcessor approvalProcessor = new ApprovalProcessor((ID) stepObject[0], (ID) stepObject[1]);
                FlowNodeGroup nextNodes = approvalProcessor.getNextNodes();
                if (!nextNodes.getGroupId().equals(checkUseGroup)) {
                    throw new DataSpecificationNoRollbackException(Language.L("由于更改数据导致流程变化，你需要重新审批"));
                }
            }
        }

        final ApprovalState state = (ApprovalState) ApprovalState.valueOf(stepRecord.getInt("state"));

        if (CommonsUtils.hasLength(ccUsers)) {
            stepRecord.setIDArray("ccUsers", ccUsers.toArray(new ID[0]));
        }
        if (CommonsUtils.hasLength(ccAccounts)) {
            stepRecord.setString("ccAccounts", StringUtils.join(ccAccounts, ","));
        }

        super.update(stepRecord);
        final ID stepRecordId = stepRecord.getPrimary();

        final Object[] stepObject = Application.createQueryNoFilter(
                "select recordId,approvalId,node,prevNode,createdOn from RobotApprovalStep where stepId = ?")
                .setParameter(1, stepRecordId)
                .unique();
        final ID submitter = getSubmitter((ID) stepObject[0], (ID) stepObject[1]);
        final ID recordId = (ID) stepObject[0];
        final ID approvalId = (ID) stepObject[1];
        final String currentNode = (String) stepObject[2];
        final ID approver = UserContextHolder.getUser();
        final String remark = stepRecord.getString("remark");

        final Entity entityMeta = MetadataHelper.getEntity(recordId.getEntityCode());
        final String entityLabel = EasyMetaFactory.getLabel(entityMeta);

        // 抄送
        String ccMsg = Language.L("@%s 提交的 %s 审批已由 @%s %s，请知悉",
                submitter, entityLabel, approver, Language.L(state));
        if (StringUtils.isNotBlank(remark)) ccMsg += "\n > " + remark;
        sendCcMsgs(recordId, ccMsg, ccUsers, ccAccounts);

        // 更新主记录
        final Record recordOfMain = EntityHelper.forUpdate(recordId, approver, false);
        setApprovalLastX(recordOfMain, approver, remark);

        // 拒绝了直接返回
        if (state == ApprovalState.REJECTED || state == ApprovalState.BACKED) {
            // 拒绝了，同一节点的其他审批人全部作废
            cancelAliveSteps(recordId, approvalId, currentNode, stepRecordId, true);

            Collection<ID> backedSteps = null;

            // 退回
            if (state == ApprovalState.BACKED) {
                backedSteps = createBackedNodes(currentNode, nextNode, recordId, approvalId, approver, remark);

                Set<ID> backedApprovers = new HashSet<>();
                for (ID id : backedSteps) {
                    backedApprovers.add((ID) QueryHelper.queryFieldValue(id, "approver"));
                }

                recordOfMain.setString(EntityHelper.ApprovalStepNode, nextNode);
                setApprovalStepX37(recordOfMain, backedApprovers);
                super.update(recordOfMain);
            }
            // 驳回
            else {
                recordOfMain.setInt(EntityHelper.ApprovalState, ApprovalState.REJECTED.getState());
                recordOfMain.setNull(EntityHelper.ApprovalStepNode);
                setApprovalStepX37(recordOfMain, null);
                super.update(recordOfMain);

                String rejectedMsg = Language.L("@%s 驳回了你的 %s 审批，请重新提交", approver, entityLabel);
                if (StringUtils.isNotBlank(remark)) rejectedMsg += "\n > " + remark;
                sendNotification(submitter, rejectedMsg, recordId);

                execTriggersWhenSR(recordOfMain, TriggerWhen.REJECTED);
            }

            ApprovalHub.instance.awareApprove(stepRecordId, backedSteps, ccUsers);
            return;
        }

        // 或签/会签
        boolean goNextNode = true;

        // 自由审批
        boolean freeApproval = nextNode != null && nextNode.endsWith(KEY_FREE44);
        if (freeApproval) nextNode = nextNode.substring(0, nextNode.length() - KEY_FREE44.length());

        final String approveMsg = ApprovalHelper.buildApproveMsg(entityMeta);

        // 或签:一人通过其他作废
        if (FlowNode.SIGN_OR.equals(signMode)) {
            cancelAliveSteps(recordId, approvalId, currentNode, stepRecordId, true);
        }
        // 会签:检查是否都签了
        else {
            Object[][] currentNodeApprovers = Application.createQueryNoFilter(
                    "select state,isWaiting,stepId from RobotApprovalStep where recordId = ? and approvalId = ? and node = ? and isCanceled = 'F' and isWaiting = 'F'")
                    .setParameter(1, recordId)
                    .setParameter(2, approvalId)
                    .setParameter(3, currentNode)
                    .array();
            for (Object[] o : currentNodeApprovers) {
                if ((Integer) o[0] == ApprovalState.DRAFT.getState()) {
                    goNextNode = false;
                    break;
                }
            }
        }

        // 无审批人自动跳过
        if (goNextNode) {
            createSkippedSteps(recordId, approvalId, skippedNodes, approver, currentNode);
        }

        // 下一步批次号（跳过节点后需重新生成，避免复用此前的等待步骤批次）
        String nextNodeBatch = null;
        if (nextApprovers != null && nextNode != null) {
            String nextNodeFree = nextNode + (freeApproval ? KEY_FREE44 : "");
            nextNodeBatch = goNextNode && !skippedNodes.isEmpty()
                    ? getNewBatchNo(recordId, approvalId, nextNodeFree)
                    : getBatchNo(recordId, approvalId, nextNodeFree);
        }

        // 会签:更新下一步审批人可以开始了（若有）
        if (!FlowNode.SIGN_OR.equals(signMode) && goNextNode && nextNode != null) {
            Object[][] nextNodeApprovers = Application.createQueryNoFilter(
                    "select stepId,approver from RobotApprovalStep where recordId = ? and approvalId = ? and node = ? and isWaiting = 'T' and isCanceled = 'F'")
                    .setParameter(1, recordId)
                    .setParameter(2, approvalId)
                    .setParameter(3, nextNode)
                    .array();
            for (Object[] o : nextNodeApprovers) {
                Record r = EntityHelper.forUpdate((ID) o[0], approver);
                r.setBoolean("isWaiting", false);
                if (!skippedNodes.isEmpty() && nextNodeBatch != null) {
                    r.setString("nodeBatch", nextNodeBatch);
                }
                super.update(r);

                sendNotification((ID) o[1], approveMsg, recordId);
            }
        }

        // 最终状态（审批通过）
        if (goNextNode && (nextApprovers == null || nextNode == null)) {
            recordOfMain.setNull(EntityHelper.ApprovalStepNode);
            setApprovalStepX37(recordOfMain, null);
            super.update(recordOfMain);

            String approvedMsg = Language.L("你提交的 %s 已审批通过", entityLabel);
            if (StringUtils.isNotBlank(remark)) approvedMsg += "\n > " + remark;
            sendNotification(submitter, approvedMsg, recordId);

            Application.getEntityService(recordId.getEntityCode()).approve(recordId, ApprovalState.APPROVED, approver);

            execSopSteps38(recordOfMain);
            ApprovalHub.instance.awareApprove(stepRecordId, null, ccUsers);
            return;
        }

        // 进入下一步
        if (goNextNode) {
            recordOfMain.setString(EntityHelper.ApprovalStepNode, nextNode);
            setApprovalStepX37(recordOfMain, nextApprovers);
            super.update(recordOfMain);

            // v3.7 触发器
            execTriggersWhenNodeApproved(recordOfMain, approvalId, currentNode);
        }

        // 下一步审批人
        Set<ID> nextSteps = new HashSet<>();
        if (nextApprovers != null) {
            FlowNode nextNodeMeta = nextNode == null ? null : ApprovalHelper.getFlowNode(approvalId, nextNode);
            for (ID to : nextApprovers) {
                ID created = createStepIfNeed(
                        recordId, approvalId, nextNode, to, !goNextNode, currentNode, (Date) stepObject[4], nextNodeBatch, nextNodeMeta);
                if (created != null) nextSteps.add(created);

                // 非会签通知审批
                if (goNextNode && created != null) {
                    sendNotification(to, approveMsg, recordId);
                }
            }
        }

        execSopSteps38(recordOfMain);
        ApprovalHub.instance.awareApprove(stepRecordId, nextSteps, ccUsers);
    }

    /**
     * 撤回/撤销
     *
     * @param recordId
     * @param approvalId
     * @param currentNode
     * @param isRevoke 是否为撤销（仅针对审批完成的）
     */
    public void txCancel(ID recordId, ID approvalId, String currentNode, boolean isRevoke) {
        final ID opUser = UserContextHolder.getUser();
        final ApprovalState useState = isRevoke ? ApprovalState.REVOKED : ApprovalState.CANCELED;

        final boolean isAdmin = UserHelper.isAdmin(opUser);

        if (isRevoke) {
            boolean canRevoke = Application.getPrivilegesManager().allow(opUser, AllowRevokeApproval);
            if (!(isAdmin || canRevoke)) {
                throw new OperationDeniedException(Language.L("你无权撤销审批"));
            }
        } else {
            boolean canRevoke = Application.getPrivilegesManager().allow(opUser, AllowRevokeApproval);
            ID s = ApprovalHelper.getSubmitter(recordId, approvalId);
            if (!(canRevoke || opUser.equals(s))) {
                throw new OperationDeniedException(Language.L("你无权撤回审批"));
            }
        }

        Record step = EntityHelper.forNew(EntityHelper.RobotApprovalStep, opUser);
        step.setID("recordId", recordId);
        step.setID("approvalId", approvalId == null ? APPROVAL_NOID : approvalId);
        step.setID("approver", opUser);
        step.setInt("state", useState.getState());
        step.setString("node", isRevoke ? FlowNode.NODE_REVOKED : FlowNode.NODE_CANCELED);
        step.setString("prevNode", currentNode);
        super.create(step);

        // 已审批-撤销
        if (isRevoke) {
            Application.getEntityService(recordId.getEntityCode()).approve(recordId, ApprovalState.REVOKED, opUser);
        } else {
            Record recordOfMain = EntityHelper.forUpdate(recordId, UserService.SYSTEM_USER, false);
            recordOfMain.setInt(EntityHelper.ApprovalState, useState.getState());
            recordOfMain.setNull(EntityHelper.ApprovalStepNode);
            setApprovalStepX37(recordOfMain, null);
            super.update(recordOfMain);

            ApprovalHub.instance.awareCancel(step.getPrimary());
            execTriggersWhenSR(recordOfMain, TriggerWhen.REJECTED);
        }
    }

    // 创建审批步骤
    private ID createStepIfNeed(ID recordId, ID approvalId, String node, ID approver, boolean isWaiting, String prevNode, Date afterCreate, String nodeBatch, FlowNode nodeMeta) {
        Object[] hasApprover = Application.createQueryNoFilter(
                "select stepId from RobotApprovalStep where recordId = ? and approvalId = ? and node = ? and approver = ? and isCanceled = 'F' and state = 1 and createdOn >= ?")
                .setParameter(1, recordId)
                .setParameter(2, approvalId)
                .setParameter(3, node)
                .setParameter(4, approver)
                .setParameter(5, afterCreate)
                .unique();
        if (hasApprover != null) return null;

        Record step = EntityHelper.forNew(EntityHelper.RobotApprovalStep, approver);
        step.setID("recordId", recordId);
        step.setID("approvalId", approvalId);
        step.setString("node", node);
        step.setID("approver", approver);
        if (isWaiting) step.setBoolean("isWaiting", true);
        if (prevNode != null) step.setString("prevNode", prevNode);
        if (nodeBatch != null) step.setString("nodeBatch", nodeBatch);
        putNodeSnapshot(step, nodeMeta);

        step = super.create(step);
        return step.getPrimary();
    }

    // 作废流程步骤
    private Set<ID> cancelAliveSteps(ID recordId, ID approvalId, String node, ID excludeStep, boolean darftOnly) {
        String sql = "select stepId from RobotApprovalStep where recordId = ? and isCanceled = 'F'";
        if (approvalId != null) sql += " and approvalId = '" + approvalId + "'";
        if (node != null) sql += " and node = '" + node + "'";
        if (darftOnly) sql += " and state = " + ApprovalState.DRAFT.getState();

        Object[][] canceled = Application.createQueryNoFilter(sql).setParameter(1, recordId).array();
        Set<ID> ids = new HashSet<>();
        for (Object[] o : canceled) {
            if (excludeStep != null && excludeStep.equals(o[0])) {
                continue;
            }

            Record step = EntityHelper.forUpdate((ID) o[0], UserContextHolder.getUser());
            step.setBoolean("isCanceled", true);
            super.update(step);
            ids.add((ID) o[0]);
        }
        return ids;
    }

    /**
     * 获取审批的提交人
     *
     * @param recordId
     * @param approvalId
     * @return
     */
    public ID getSubmitter(ID recordId, ID approvalId) {
        ID submitter;

        // v4.3
        Entity e = MetadataHelper.getEntity(recordId.getEntityCode());
        if (e.containsField(EntityHelper.ApprovalSubmitUser)) {
            submitter = (ID) QueryHelper.queryFieldValue(recordId, EntityHelper.ApprovalSubmitUser);
            if (submitter != null) return submitter;
        }

        if (approvalId == null) {
            approvalId = (ID) QueryHelper.queryFieldValue(recordId, EntityHelper.ApprovalId);
        }

        String ckey = "ApprovalSubmitter" + recordId + approvalId;
        submitter = (ID) Application.getCommonsCache().getx(ckey);
        if (submitter != null) return submitter;

        // 动态获取:第一个创建步骤的人为提交人
        Object[] firstStep = Application.createQueryNoFilter(
                "select createdBy from RobotApprovalStep where recordId = ? and approvalId = ? and isCanceled = 'F' order by createdOn asc")
                .setParameter(1, recordId)
                .setParameter(2, approvalId)
                .unique();
        submitter = (ID) firstStep[0];

        Application.getCommonsCache().putx(ckey, submitter);
        return submitter;
    }

    /**
     * 自动审批/一键审批
     *
     * @param recordId
     * @param useApprover
     * @param useApproval
     * @return
     */
    public boolean txAutoApproved(ID recordId, ID useApprover, ID useApproval) {
        final ApprovalState currentState = ApprovalHelper.getApprovalState(recordId);
        if (currentState == ApprovalState.PROCESSING || currentState == ApprovalState.APPROVED) {
            log.warn("Invalid state {} for auto approve : {}", currentState, recordId);
            return false;
        }

        if (useApproval == null) useApproval = APPROVAL_NOID;

        // 作废之前的
        cancelAliveSteps(recordId, null, null, null, false);

        String batchNo = getBatchNo(recordId, useApproval, FlowNode.NODE_ROOT);
        ID stepId = createStepIfNeed(recordId, useApproval, FlowNode.NODE_AUTOAPPROVAL, useApprover,
                false, FlowNode.NODE_ROOT, CalendarUtils.now(), batchNo, null);

        Record step = EntityHelper.forUpdate(stepId, useApprover, false);
        step.setInt("state", ApprovalState.APPROVED.getState());
        step.setString("remark", Language.L("自动审批"));
        super.update(step);

        // 更新记录审批状态
        Record recordOfMain = EntityHelper.forUpdate(recordId, useApprover, false);
        recordOfMain.setID(EntityHelper.ApprovalId, useApproval);
        recordOfMain.setString(EntityHelper.ApprovalStepNode, FlowNode.NODE_AUTOAPPROVAL);
        setApprovalStepX37(recordOfMain, null);
        setApprovalLastX(recordOfMain, useApprover, Language.L("自动审批"));
        super.update(recordOfMain);

        // NOTE 自动审批不会给提交人发通知

        Application.getEntityService(recordId.getEntityCode()).approve(recordId, ApprovalState.APPROVED, useApprover);
        return true;
    }

    /**
     * 自动提交
     *
     * @param recordId
     * @param useApprover
     * @param useApproval
     * @see ApprovalProcessor#submit(JSONObject)
     */
    public void txAutoSubmit(ID recordId, ID useApprover, ID useApproval) {
        final ApprovalState currentState = ApprovalHelper.getApprovalState(recordId);
        if (currentState == ApprovalState.PROCESSING || currentState == ApprovalState.APPROVED) {
            log.warn("Invalid state {} for auto submit : {}", currentState, recordId);
            return;
        }

        ApprovalProcessor approvalProcessor = new ApprovalProcessor(recordId, useApproval);
        approvalProcessor.setUser(useApprover);
        FlowNodeGroup nextNodes = approvalProcessor.getNextNodes();

        Set<ID> approverList = nextNodes.getApproveUsers(useApprover, recordId, null);
        if (approverList.isEmpty()) {
            if (nextNodes.getApprovalNode() != null || !nextNodes.hasSkippedNodes()) {
                throw new ConfigurationException(Language.L("选择的审批流程至少配置一个审批人"));
            }
        }

        Set<ID> ccUsers = nextNodes.getCcUsers(useApprover, recordId, null);
        Set<String> ccAccounts = nextNodes.getCcAccounts(recordId);

        Record recordOfMain = EntityHelper.forUpdate(recordId, useApprover, false);
        recordOfMain.setID(EntityHelper.ApprovalId, useApproval);
        recordOfMain.setInt(EntityHelper.ApprovalState, ApprovalState.PROCESSING.getState());
        FlowNode nextApprovalNode = nextNodes.getApprovalNode();
        if (nextApprovalNode == null) {
            recordOfMain.setNull(EntityHelper.ApprovalStepNode);
        } else {
            recordOfMain.setString(EntityHelper.ApprovalStepNode, nextApprovalNode.getNodeId());
        }
        txSubmit(recordOfMain, ccUsers, ccAccounts, approverList, nextNodes.getSkippedNodes());

        // 共享的
        Set<ID> ccs4share = nextNodes.getCcUsers4Share(useApprover, recordId, null);
        ApprovalProcessor.share2CcIfNeed(recordId, ccs4share);
    }

    /**
     * 转审
     *
     * @param sourceStepId
     * @param approver
     * @param remarks
     * @return
     */
    public boolean txReferral(ID sourceStepId, ID approver, Object[] remarks) {
        String remark = remarks != null ? (String) remarks[0] : null;
        String remarkAttachments = remarks != null && remarks.length > 1 ? (String) remarks[1] : null;

        final Record sourceStep = QueryHelper.recordNoFilter(sourceStepId);
        final ID recordId = sourceStep.getID("recordId");
        final ID oldApprover = sourceStep.getID("approver");

        // 标记转审
        String attrMore = sourceStep.getString("attrMore");
        JSONObject attrMoreJson = JSONUtils.wellFormat(attrMore) ? JSON.parseObject(attrMore) : new JSONObject();
        attrMoreJson.put("referralFrom", oldApprover.toLiteral());
        attrMoreJson.remove("referralRemark");
        attrMoreJson.remove("referralAttachments");
        if (StringUtils.isNotBlank(remark)) attrMoreJson.put("referralRemark", remark);
        JSONArray referralAttachments = parseRemarkAttachments(remarkAttachments);
        if (referralAttachments != null) attrMoreJson.put("referralAttachments", referralAttachments);

        Record sourceStepUpdate = EntityHelper.forUpdate(sourceStepId, approver);
        sourceStepUpdate.setString("attrMore", attrMoreJson.toJSONString());
        sourceStepUpdate.setID("approver", approver);
        sourceStepUpdate.setDate(EntityHelper.CreatedOn, CalendarUtils.now());  // 使用当前时间
        super.update(sourceStepUpdate);

        // fix:4.3.8 转审更新当前审批人
        if (MetadataHelper.getEntity(recordId.getEntityCode()).containsField(EntityHelper.ApprovalStepUsers)) {
            Object cApprovers = QueryHelper.queryFieldValue(recordId, "approvalStepUsers");
            Set<ID> set = new HashSet<>();
            if (cApprovers != null) CollectionUtils.addAll(set, (ID[]) cApprovers);
            set.remove(oldApprover);
            set.add(approver);

            Record recordOfMain = EntityHelper.forUpdate(recordId, approver);
            recordOfMain.setIDArray(EntityHelper.ApprovalStepUsers, set.toArray(new ID[0]));
            super.update(recordOfMain);
        }

        String approveMsg = ApprovalHelper.buildApproveMsg(recordId);
        approveMsg += "\n > " + Language.L("由 %s 转审给你", UserHelper.getName(oldApprover));
        if (StringUtils.isNotBlank(remark)) approveMsg += "\n > " + remark;
        sendNotification(approver, approveMsg, recordId);

        ApprovalHub.instance.awareApprove(sourceStepId, Collections.singleton(sourceStepId), TYPE_REFERRAL);
        return true;
    }

    /**
     * 加签
     *
     * @param sourceStepId
     * @param approvers
     * @param remarks
     * @return
     */
    public int txCountersign(ID sourceStepId, ID[] approvers, Object[] remarks) {
        String remark = remarks != null ? (String) remarks[0] : null;
        String remarkAttachments = remarks != null && remarks.length > 1 ? (String) remarks[1] : null;

        final Record sourceStep = QueryHelper.recordNoFilter(sourceStepId);
        final ID approver = sourceStep.getID("approver");
        final ID recordId = sourceStep.getID("recordId");
        final ID approvalId = sourceStep.getID("approvalId");
        final String node = sourceStep.getString("node");
        final String prevNode = sourceStep.getString("prevNode");
        final String nodeBatch = sourceStep.getString("nodeBatch");

        final JSONObject nodeSnapshot = new JSONObject();
        putNodeSnapshot(nodeSnapshot, ApprovalHelper.getFlowNode(approvalId, node));

        String approveMsg = ApprovalHelper.buildApproveMsg(recordId);
        approveMsg += "\n > " + Language.L("由 %s 加签给你", UserHelper.getName(approver));
        if (StringUtils.isNotBlank(remark)) approveMsg += "\n > " + remark;

        final Date fakeDate = CalendarUtils.parse("2019-01-31");

        List<ID> c = new ArrayList<>();
        for (ID to : approvers) {
            if (to.equals(approver)) continue;
            ID created = createStepIfNeed(recordId, approvalId, node, to, Boolean.FALSE, prevNode, fakeDate, nodeBatch, null);

            if (created != null) {
                // 标记加签
                Record newStepUpdate = EntityHelper.forUpdate(created, UserService.SYSTEM_USER);
                JSONObject attrMoreJson = JSONUtils.toJSONObject("countersignFrom", approver.toLiteral());
                attrMoreJson.putAll(nodeSnapshot);
                if (StringUtils.isNotBlank(remark)) attrMoreJson.put("countersignRemark", remark);
                JSONArray countersignAttachments = parseRemarkAttachments(remarkAttachments);
                if (countersignAttachments != null) attrMoreJson.put("countersignAttachments", countersignAttachments);
                newStepUpdate.setString("attrMore", attrMoreJson.toJSONString());
                super.update(newStepUpdate);

                sendNotification(to, approveMsg, recordId);
                c.add(created);
            }
        }

        // fix:4.3.8 加签更新当前审批人
        if (MetadataHelper.getEntity(recordId.getEntityCode()).containsField(EntityHelper.ApprovalStepUsers)) {
            Object cApprovers = QueryHelper.queryFieldValue(recordId, "approvalStepUsers");
            if (cApprovers != null) {
                Set<ID> set = new HashSet<>();
                CollectionUtils.addAll(set, (ID[]) cApprovers);
                CollectionUtils.addAll(set, approvers);

                Record recordOfMain = EntityHelper.forUpdate(recordId, approver);
                recordOfMain.setIDArray(EntityHelper.ApprovalStepUsers, set.toArray(new ID[0]));
                super.update(recordOfMain);
            }
        }

        ApprovalHub.instance.awareApprove(sourceStepId, c, TYPE_COUNTERSIGN);
        return c.size();
    }

    // 创建回退节点
    private List<ID> createBackedNodes(String currentNode, String rejectNode, ID recordId, ID approvalId, ID approver, String remark) {
        // 1.最近提交的
        Object[] lastRoot = Application.createQueryNoFilter(
                "select createdOn from RobotApprovalStep where prevNode = 'ROOT' and recordId = ? and approvalId = ? order by createdOn desc")
                .setParameter(1, recordId)
                .setParameter(2, approvalId)
                .unique();

        // 2.获取回退到的节点备用
        Object[][] prevNodes = Application.createQueryNoFilter(
                "select approver,isCanceled,stepId from RobotApprovalStep where node = ? and recordId = ? and approvalId = ? and createdOn >= ? order by createdOn desc")
                .setParameter(1, rejectNode)
                .setParameter(2, recordId)
                .setParameter(3, approvalId)
                .setParameter(4, lastRoot[0])
                .array();

        String entityLabel = EasyMetaFactory.getLabel(MetadataHelper.getEntity(recordId.getEntityCode()));
        String nodeBatch = getBatchNo(recordId, approvalId, rejectNode);
        FlowNode rejectNodeMeta = ApprovalHelper.getFlowNode(approvalId, rejectNode);

        Set<ID> uniqueApprovers = new HashSet<>();
        List<ID> stepIds = new ArrayList<>();

        // 3.复制退回到的节点
        for (Object[] o : prevNodes) {
            // 多次退回会有多个节点，这里通过审批人排重
            if (uniqueApprovers.contains((ID) o[0])) continue;
            uniqueApprovers.add((ID) o[0]);

            Record step = EntityHelper.forNew(EntityHelper.RobotApprovalStep, approver);
            step.setString("node", rejectNode);
            step.setString("prevNode", currentNode);
            step.setID("recordId", recordId);
            step.setID("approvalId", approvalId);
            step.setID("approver", (ID) o[0]);
            step.setString("nodeBatch", nodeBatch);
            putNodeSnapshot(step, rejectNodeMeta);
            super.create(step);
            stepIds.add(step.getPrimary());

            // 通知退回
            if (!(Boolean) o[1]) {
                String backedMsg = Language.L("@%s 退回了你的 %s 审批，请重新审批", o[0], entityLabel);
                if (StringUtils.isNotBlank(remark)) backedMsg += "\n > " + remark;
                sendNotification((ID) o[0], backedMsg, recordId);
            }

            // 标记为退回
            Record backed = EntityHelper.forUpdate((ID) o[2], approver);
            backed.setBoolean("isBacked", true);
            super.update(backed);
        }
        return stepIds;
    }

    private String getBatchNo(ID recordId, ID approvalId, String node) {
        Object[][] steps = Application.getQueryFactory().createQueryNoFilter(
                "select node,nodeBatch,isCanceled,state from RobotApprovalStep where recordId = ? and approvalId = ? order by createdOn desc")
                .setParameter(1, recordId)
                .setParameter(2, approvalId)
                .array();

        Object[] lastNode = steps.length > 0 ? steps[0] : null;
        if (lastNode != null && !Boolean.TRUE.equals(lastNode[2]) && lastNode[0].equals(node)) {
            return (String) lastNode[1];
        }

        if (lastNode == null || lastNode[1] == null) {
            Object[] o = Application.getQueryFactory().createQueryNoFilter(
                    "select count(distinct stepId) from RobotApprovalStep where recordId = ?")
                    .setParameter(1, recordId)
                    .unique();
            return String.format("%s-%d", node, (Long) o[0]);
        }

        // 自由审批
        if (node.endsWith(KEY_FREE44)
                && (Boolean) lastNode[2] == false
                && (Integer) lastNode[3] == ApprovalState.DRAFT.getState()) {
            return (String) lastNode[1];
        }

        int maxIndex = -1;
        for (Object[] step : steps) {
            maxIndex = Math.max(maxIndex, getBatchIndex((String) step[1]));
        }
        return String.format("%s-%d", node, maxIndex < 0 ? 1 : maxIndex + 1);
    }

    private String getNewBatchNo(ID recordId, ID approvalId, String node) {
        Object[][] steps = Application.getQueryFactory().createQueryNoFilter(
                "select nodeBatch from RobotApprovalStep where recordId = ? and approvalId = ?")
                .setParameter(1, recordId)
                .setParameter(2, approvalId)
                .array();

        int maxIndex = -1;
        for (Object[] step : steps) {
            maxIndex = Math.max(maxIndex, getBatchIndex((String) step[0]));
        }
        return String.format("%s-%d", node, maxIndex < 0 ? 1 : maxIndex + 1);
    }

    static int getBatchIndex(String batch) {
        if (batch == null) return -1;
        int idx = batch.lastIndexOf('-');
        if (idx < 0 || idx == batch.length() - 1) return -1;
        try {
            return Integer.parseInt(batch.substring(idx + 1));
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    // Clear or set lastXXX
    private void setApprovalLastX(Record record, ID approver, String remark) {
        Entity entity = record.getEntity();

        if (entity.containsField(EntityHelper.ApprovalLastUser)) {
            if (approver == null) record.setNull(EntityHelper.ApprovalLastUser);
            else record.setID(EntityHelper.ApprovalLastUser, approver);
        }

        if (entity.containsField(EntityHelper.ApprovalLastTime)) {
            if (approver == null) record.setNull(EntityHelper.ApprovalLastTime);
            else record.setDate(EntityHelper.ApprovalLastTime, CalendarUtils.now());
        }

        if (entity.containsField(EntityHelper.ApprovalLastRemark)) {
            if (remark == null) record.setNull(EntityHelper.ApprovalLastRemark);
            else record.setString(EntityHelper.ApprovalLastRemark, remark);
        }
    }

    // Clear or set stepXXX
    private void setApprovalStepX37(Record record, Object nextApprovers) {
        if (!record.getEntity().containsField(EntityHelper.ApprovalStepUsers)) return;

        ID[] nextApproversFix = null;
        if (nextApprovers instanceof ID[]) {
            nextApproversFix = (ID[]) nextApprovers;
        } else if (nextApprovers instanceof Collection) {
            //noinspection unchecked
            nextApproversFix = ((Collection<ID>) nextApprovers).toArray(new ID[0]);
        }

        // clear
        if (nextApproversFix == null) {
            // NOTE 保留不清空???
            record.setNull(EntityHelper.ApprovalStepUsers);
            // v3.9 保留审批步骤
//            record.setNull(EntityHelper.ApprovalStepNodeName);
            return;
        }

        // v3.7-1
        record.setIDArray(EntityHelper.ApprovalStepUsers, nextApproversFix);

        // v3.7-2
        String approvalStepNode = record.getString(EntityHelper.ApprovalStepNode);
        ID approvalId = record.getID(EntityHelper.ApprovalId);
        if (approvalStepNode != null && approvalId == null) {
            approvalId = (ID) QueryHelper.queryFieldValue(record.getPrimary(), EntityHelper.ApprovalId);
        }

        if (approvalId == null || approvalStepNode == null) {
            log.warn("No [approvalId] or [approvalStepNode] value found : {}", record.getPrimary());
        } else {
            String name = ApprovalHelper.getNodeNameById(approvalStepNode, approvalId, true);
            record.setString(EntityHelper.ApprovalStepNodeName, name);
        }
    }

    // 抄送
    private void sendCcMsgs(ID recordId, String ccMsg, Set<ID> ccUsers, Set<String> ccAccounts) {
        if (CommonsUtils.hasLength(ccUsers)) {
            for (ID cc : ccUsers) {
                sendNotification(cc, ccMsg, recordId);
            }
        }

        // v3.2 外部人员
        if (CommonsUtils.hasLength(ccAccounts)) {
            String mobileMsg = MessageBuilder.formatMessage(ccMsg, Boolean.FALSE);
            String emailSubject = Language.L("审批通知");
            String emailMsg = MessageBuilder.formatMessage(ccMsg, Boolean.TRUE);

            TransactionManual.registerAfterCommit(() -> {
                for (String me : ccAccounts) {
                    if (SMSender.availableSMS() && RegexUtils.isCNMobile(me)) SMSender.sendSMSQuietly(me, mobileMsg);
                    if (SMSender.availableMail() && RegexUtils.isEMail(me)) SMSender.sendMailQuietly(me, emailSubject, emailMsg);
                }
            });
        }
    }

    // 发送系统通知
    private void sendNotification(ID to, String message, ID recordId) {
        if (CommandArgs.getBoolean(CommandArgs._DisNotificationApproval)) {
            log.warn("Use _DisNotificationApproval : {} < {}", message, to);
            return;
        }
        Application.getNotifications().send(MessageBuilder.createApproval(to, message, recordId));
    }

    /**
     * @param approvalRecord
     * @param when
     * @see com.rebuild.core.service.general.GeneralEntityService#approve(ID, ApprovalState, ID)
     */
    private void execTriggersWhenSR(Record approvalRecord, TriggerWhen when) {
        final RobotTriggerManual triggerManual = new RobotTriggerManual();
        final ID approvalUser = UserService.SYSTEM_USER;

        // 传导给明细（若有）
        for (Entity de : approvalRecord.getEntity().getDetialEntities()) {
            TriggerAction[] deHasTriggers = RobotTriggerManager.instance.getActions(de, when);
            if (deHasTriggers.length > 0) {
                for (ID did : QueryHelper.detailIdsNoFilter(approvalRecord.getPrimary(), de)) {
                    Record dAfter = EntityHelper.forUpdate(did, approvalUser, false);
                    if (when == TriggerWhen.SUBMIT) {
                        triggerManual.onSubmit(
                                OperatingContext.create(approvalUser, InternalPermission.APPROVAL, null, dAfter));
                    } else if (when == TriggerWhen.REJECTED) {
                        triggerManual.onRejectedOrCancel(
                                OperatingContext.create(approvalUser, InternalPermission.APPROVAL, null, dAfter));
                    }
                }
            }
        }

        // 本记录
        if (when == TriggerWhen.SUBMIT) {
            triggerManual.onSubmit(
                    OperatingContext.create(approvalUser, InternalPermission.APPROVAL, null, approvalRecord));
        } else if (when == TriggerWhen.REJECTED) {
            triggerManual.onRejectedOrCancel(
                    OperatingContext.create(approvalUser, InternalPermission.APPROVAL, null, approvalRecord));
        }
    }

    /**
     * @param approvalRecord
     * @param approvalId
     * @param currentNode
     * @see com.rebuild.core.service.general.GeneralEntityService#approve(ID, ApprovalState, ID)
     * @see RobotTriggerObserver#allowWhenApproved(TriggerAction, OperatingContext)
     */
    private void execTriggersWhenNodeApproved(Record approvalRecord, ID approvalId, String currentNode) {
        final RobotTriggerManual triggerManual = new RobotTriggerManual();
        final ID approvalUser = UserService.SYSTEM_USER;

        FlowParser flowParser = RobotApprovalManager.instance
                .getFlowDefinition(approvalRecord.getEntity(), approvalId).createFlowParser();
        FlowNode flowNode = flowParser.getNode(currentNode);
        String specNodeName = flowNode.getNodeName();
        // 未填写名称
        if (StringUtils.isBlank(specNodeName)) specNodeName = "@" + flowNode.getNodeId();

        List<ID> allowTriggers = new ArrayList<>();

        try {
            // 传导给明细（若有）
            for (Entity de : approvalRecord.getEntity().getDetialEntities()) {
                TriggerAction[] deHasTriggers = RobotTriggerManager.instance.getActions(de, TriggerWhen.APPROVED);
                for (TriggerAction t : deHasTriggers) {
                    if (isSpecApproveNode(t, specNodeName)) allowTriggers.add(t.getActionContext().getConfigId());
                }

                if (!allowTriggers.isEmpty()) {
                    RobotTriggerObserver.setAllowTriggersOnNodeApproved(allowTriggers.toString());
                    for (ID did : QueryHelper.detailIdsNoFilter(approvalRecord.getPrimary(), de)) {
                        Record dAfter = EntityHelper.forUpdate(did, approvalUser, false);
                        triggerManual.onApproved(
                                OperatingContext.create(approvalUser, InternalPermission.APPROVAL, null, dAfter));
                    }

                    RobotTriggerObserver.clearAllowTriggersOnNodeApproved();
                    allowTriggers.clear();
                }
            }

            // 本记录
            TriggerAction[] hasTriggers = RobotTriggerManager.instance.getActions(approvalRecord.getEntity(), TriggerWhen.APPROVED);
            for (TriggerAction t : hasTriggers) {
                if (isSpecApproveNode(t, specNodeName)) allowTriggers.add(t.getActionContext().getConfigId());
            }

            if (!allowTriggers.isEmpty()) {
                RobotTriggerObserver.setAllowTriggersOnNodeApproved(allowTriggers.toString());
                triggerManual.onApproved(
                        OperatingContext.create(approvalUser, InternalPermission.APPROVAL, null, approvalRecord));
            }

        } finally {
            RobotTriggerObserver.clearAllowTriggersOnNodeApproved();
        }
    }

    private boolean isSpecApproveNode(TriggerAction action, String nodeName) {
        JSONArray whenApproveNodes = ((JSONObject) action.getActionContext().getActionContent())
                .getJSONArray("whenApproveNodes");
        if (whenApproveNodes == null || whenApproveNodes.isEmpty()) return false;
        return whenApproveNodes.contains(nodeName) || whenApproveNodes.contains("*");
    }

    private void execSopSteps38(Record approvalRecord) {
        RbvFunction.call().onApproveManual(approvalRecord);
    }

    /**
     * 备注附件为可选的 JSON 数组串，非法时忽略而不中断转审/加签
     *
     * @param attachments
     * @return
     */
    private static JSONArray parseRemarkAttachments(String attachments) {
        if (attachments == null || attachments.length() <= 2) return null;

        try {
            return JSON.parseArray(attachments);
        } catch (Exception ex) {
            log.warn("Invalid remark attachments : {}", attachments);
            return null;
        }
    }
}
