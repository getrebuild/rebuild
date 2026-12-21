/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.service.approval;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.privileges.UserHelper;
import org.springframework.util.Assert;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1个审批节点+N个抄送节点
 *
 * @author devezhao
 * @see FlowNode
 * @since 2019/07/11
 */
public class FlowNodeGroup {

    private Set<FlowNode> nodes = new HashSet<>();

    private final List<FlowNode> skippedNodes = new ArrayList<>();

    protected FlowNodeGroup() {
        super();
    }

    /**
     * @param node
     */
    protected void addNode(FlowNode node) {
        Assert.isNull(getApprovalNode(), "Cannot add multiple approved nodes");
        nodes.add(node);
    }

    /**
     * @param node
     */
    protected void addSkippedNode(FlowNode node) {
        skippedNodes.add(node);
    }

    /**
     * @return
     */
    public List<FlowNode> getSkippedNodes() {
        return skippedNodes;
    }

    /**
     * @return
     */
    public boolean hasSkippedNodes() {
        return !skippedNodes.isEmpty();
    }

    /**
     * @return
     * FlowNode#allowSelfSelecting()
     */
    public boolean allowSelfSelectingCc() {
        for (FlowNode node : nodes) {
            if (node.getType().equals(FlowNode.TYPE_CC) && node.allowSelfSelecting()) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return
     * @see FlowNode#allowSelfSelecting()
     */
    public boolean allowSelfSelectingApprover() {
        FlowNode node = getApprovalNode();
        return node != null && node.allowSelfSelecting();
    }

    /**
     * @return
     * @see FlowNode#allowFinish()
     */
    public boolean allowFinish() {
        FlowNode node = getApprovalNode();
        return node != null && node.allowFinish();
    }

    /**
     * @return
     * @see FlowNode#freeApproval()
     */
    public boolean freeApproval() {
        FlowNode node = getApprovalNode();
        return node != null && node.freeApproval();
    }

    /**
     * @param operator
     * @param recordId
     * @param selectUsers
     * @return
     */
    public Set<ID> getCcUsers(ID operator, ID recordId, JSONObject selectUsers) {
        Set<ID> users = new HashSet<>();
        // 一般就一个，但不排除多个 CC 节点
        for (FlowNode node : nodes) {
            if (FlowNode.TYPE_CC.equals(node.getType())) {
                users.addAll(node.getSpecUsers(operator, recordId));
            }
        }

        if (selectUsers != null) {
            users.addAll(UserHelper.parseUsers(selectUsers.getJSONArray("selectCcs"), recordId, Boolean.TRUE));
        }
        return users;
    }

    /**
     * @param operator
     * @param recordId
     * @param selectUsers
     * @return
     */
    public Set<ID> getCcUsers4Share(ID operator, ID recordId, JSONObject selectUsers) {
        Set<ID> users = new HashSet<>();
        FlowNode firstNode = null;
        for (FlowNode node : nodes) {
            if (FlowNode.TYPE_CC.equals(node.getType()) && node.allowCcAutoShare()) {
                users.addAll(node.getSpecUsers(operator, recordId));

                if (firstNode == null) {
                    firstNode = node;
                }
            }
        }

        // 因为 CC 会合并，此处以第一个 CC 节点的设置为准
        if (firstNode != null && selectUsers != null) {
            users.addAll(UserHelper.parseUsers(selectUsers.getJSONArray("selectCcs"), recordId, Boolean.TRUE));
        }
        return users;
    }

    /**
     * @param recordId
     * @return
     */
    public Set<String> getCcAccounts(ID recordId) {
        Set<String> mobileOrEmails = new HashSet<>();
        // 一般就一个，但不排除多个 CC 节点
        for (FlowNode node : nodes) {
            if (FlowNode.TYPE_CC.equals(node.getType())) {
                mobileOrEmails.addAll(node.getCcAccounts(recordId));
            }
        }
        return mobileOrEmails;
    }

    /**
     * @param operator
     * @param recordId
     * @param selectUsers
     * @return
     */
    public Set<ID> getApproveUsers(ID operator, ID recordId, JSONObject selectUsers) {
        Set<ID> users = new HashSet<>();

        FlowNode node = getApprovalNode();
        if (node != null) {
            users.addAll(node.getSpecUsers(operator, recordId));
        }

        if (selectUsers != null) {
            users.addAll(UserHelper.parseUsers(selectUsers.getJSONArray("selectApprovers"), recordId, Boolean.TRUE));
        }
        return users;
    }

    /**
     * 如果没有审批节点了就当做最终审批
     *
     * @return
     */
    public boolean isLastStep() {
        if (freeApproval()) return false;
        // 无后续沈朴即为结束
        return getApprovalNode() == null;
    }

    /**
     * @return
     */
    public boolean isValid() {
        return !nodes.isEmpty() || !skippedNodes.isEmpty();
    }

    /**
     * 获取审批节点
     *
     * @return
     */
    public FlowNode getApprovalNode() {
        for (FlowNode node : nodes) {
            if (FlowNode.TYPE_APPROVER.equals(node.getType())) {
                return node;
            }
        }
        return null;
    }

    /**
     * 联合审批模式
     *
     * @return
     */
    public String getSignMode() {
        FlowNode node = getApprovalNode();
        return node == null ? FlowNode.SIGN_OR : node.getSignMode();
    }
    
    /**
     * @return
     */
    public String getGroupId() {
        StringBuilder sb = new StringBuilder();
        // 跳过节点需与正常节点区分，避免流程变化校验误判
        for (FlowNode node : skippedNodes) {
            sb.append("skip:").append(node.getNodeId()).append(';');
        }
        for (FlowNode node : nodes) {
            sb.append(node.getNodeId());
        }
        return sb.toString();
    }
}
