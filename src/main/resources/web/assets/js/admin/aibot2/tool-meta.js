/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// 不单独展示的工具（协作工具由智能体的协作配置决定；LoadTools 为内部按需加载工具；
// QueryClassification、ListConfigs、ListCharts、GetConfigSchema 为依赖启用的辅助工具）
window.TOOL_HIDES = ['DelegateAgents', 'LoadTools', 'QueryClassification', 'ListConfigs', 'ListCharts', 'GetConfigSchema']

// 按作用分组展示（items 为组内内置工具及展示顺序）
window.TOOL_GROUPS = [
  { key: 'custom', title: '自定义工具' },
  {
    key: 'action',
    title: '业务操作',
    items: ['StatisticsData', 'ExportReport', 'QueryRecords', 'GetRecord', 'UpsertRecord', 'TransformRecord', 'ApproveRecord', 'CreateProjectTask', 'CreateFeed', 'SendMessage'],
  },
  { key: 'knowledge', title: '知识与帮助', items: ['SearchKnowledge', 'ReadWikiPage', 'SearchHelp'] },
  {
    key: 'build',
    title: '系统搭建',
    items: [
      'BuildApp',
      'BuildEntity',
      'BuildField',
      'BuildTrigger',
      'BuildApproval',
      'BuildAiflow',
      'BuildTransform',
      'BuildReportTemplate',
      'BuildChart',
      'BuildNavMenu',
      'BuildFormLayout',
      'BuildListLayout',
      'BuildMinAppPage',
      'BuildFrontJsCode',
      'BuildFilter',
      'BuildAviatorFormula',
      'BuildSkill',
      'BuildDeleteEntity',
      'BuildDeleteField',
      'ListEntities',
    ],
  },
  {
    key: 'external',
    title: '通用工具',
    items: ['ScheduleTask', 'UserMemory', 'HistoryChats', 'FetchUrl', 'WriteFile', 'UploadFile', 'ReadFile', 'SuggestCustom'],
  },
]

// 工具所属分组（未列入分组的归入业务操作）
window.toolGroupOf = function (name, item) {
  if (item && item.custom === true) return 'custom'
  const group = window.TOOL_GROUPS.find((g) => g.items && g.items.includes(name))
  return group ? group.key : 'action'
}

// 组内展示顺序，未列出的排后
window.toolOrderOf = function (name, groupKey) {
  const group = window.TOOL_GROUPS.find((g) => g.key === groupKey)
  const items = (group && group.items) || []
  const i = items.indexOf(name)
  return i > -1 ? i : 9999
}

// 场景预设（智能体“帮我选”）
window.TOOL_SCENARIOS = [
  { title: '数据查询', tools: ['QueryRecords', 'GetRecord', 'StatisticsData', 'ListEntities'] },
  { title: '数据录入', tools: ['UpsertRecord', 'QueryRecords', 'GetRecord', 'ListEntities', 'ReadFile', 'UploadFile'] },
  { title: '审批与协作', tools: ['ApproveRecord', 'CreateProjectTask', 'CreateFeed', 'SendMessage'] },
  { title: '知识问答', tools: ['SearchKnowledge', 'ReadWikiPage', 'SearchHelp'] },
  {
    title: '系统搭建',
    tools: [
      'BuildApp',
      'BuildEntity',
      'BuildField',
      'BuildTrigger',
      'BuildApproval',
      'BuildAiflow',
      'BuildTransform',
      'BuildReportTemplate',
      'BuildChart',
      'BuildNavMenu',
      'BuildFormLayout',
      'BuildListLayout',
      'BuildMinAppPage',
      'BuildFrontJsCode',
      'BuildFilter',
      'BuildAviatorFormula',
      'BuildSkill',
      'BuildDeleteEntity',
      'BuildDeleteField',
      'ListEntities',
    ],
  },
]

// 描述中含“管理员”即管理员专用（仅作展示标记，不做权限拦截）
window.isAdminSkill = function (description) {
  return String(description || '').includes('管理员')
}
