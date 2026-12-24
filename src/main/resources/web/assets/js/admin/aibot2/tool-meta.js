/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// 工具/技能分组元数据（管理页与智能体选择器共用）

// 按作用分组展示
window.TOOL_GROUPS = [
  { key: 'custom', title: '自定义工具' },
  { key: 'action', title: '业务操作' },
  { key: 'knowledge', title: '知识与帮助' },
  { key: 'build', title: '系统搭建' },
  { key: 'external', title: '系统工具' },
]

// 不展示的工具（协作工具由智能体的协作配置决定）
window.TOOL_HIDES = ['DelegateAgents']

// 场景预设（智能体“帮我选”）
window.TOOL_SCENARIOS = [
  { title: '数据查询', tools: ['QueryRecords', 'GetRecord', 'StatisticsData', 'QueryClassification', 'ListEntities'] },
  { title: '数据录入', tools: ['UpsertRecord', 'QueryRecords', 'GetRecord', 'ListEntities', 'ReadFile', 'UploadFile'] },
  { title: '审批与协作', tools: ['ApproveRecord', 'CreateProjectTask', 'CreateFeed', 'SendMessage'] },
  { title: '知识问答', tools: ['SearchKnowledge', 'ReadWikiPage', 'SearchHelp'] },
  {
    title: '系统搭建',
    tools: [
      'ListEntities',
      'ListConfigs',
      'ListCharts',
      'GetConfigSchema',
      'BuildApp',
      'BuildEntity',
      'BuildField',
      'BuildFormLayout',
      'BuildListLayout',
      'BuildFilter',
      'BuildAviatorFormula',
      'BuildChart',
      'BuildTrigger',
      'BuildApproval',
      'BuildTransform',
      'BuildReportTemplate',
      'BuildNavMenu',
      'BuildSkill',
      'BuildMinAppPage',
      'BuildFrontJsCode',
      'BuildDeleteEntity',
      'BuildDeleteField',
    ],
  },
]

// 工具所属分组
window.toolGroupOf = function (name, item) {
  if (item && item.custom === true) return 'custom'
  if (name.indexOf('Build') === 0 || name === 'GetConfigSchema' || name === 'ListConfigs' || name === 'ListEntities' || name === 'ListCharts') return 'build'
  if (name === 'SearchKnowledge' || name === 'SearchHelp' || name === 'ReadWikiPage') return 'knowledge'
  if (name === 'FetchUrl' || name === 'SuggestCustom' || name === 'DelegateAgents' || name === 'WriteFile' || name === 'UploadFile' || name === 'ReadFile') return 'external'
  return 'action'
}

// 组内展示顺序：按场景预设中的先后顺序，未列出的排后
window.toolOrderOf = function (name) {
  let i = 0
  for (const s of window.TOOL_SCENARIOS) {
    for (const n of s.tools) {
      if (n === name) return i
      i++
    }
  }
  return 9999
}

// 描述中含“管理员”即管理员专用（仅作展示标记，不做权限拦截）
window.isAdminSkill = function (description) {
  return String(description || '').includes('管理员')
}
