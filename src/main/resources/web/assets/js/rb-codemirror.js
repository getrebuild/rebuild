/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// CodeMirror 统一配置（搜索条快捷键与文案）

;(function () {
  'use strict'

  if (!window.CodeMirror) return

  const localeEl = document.querySelector('meta[name="rb.locale"]')
  const isZh = (localeEl ? localeEl.getAttribute('content') || '' : '').indexOf('zh') === 0
  const phrases = isZh
    ? {
        'Search:': '查找',
        '(Use /re/ syntax for regexp search)': '支持 /re/ 正则',
        'Replace:': '替换',
        'Replace all:': '全部替换',
        'With:': '替换为',
        'Replace with:': '替换为',
        'Replace?': '是否替换',
        'Yes': '是',
        'No': '否',
        'All': '全部',
        'Stop': '停止',
      }
    : null

  window.CodeMirror.defineInitHook(function (cm) {
    // 未加载 dialog 插件时不改变原有行为
    if (!cm.openDialog) return

    const extraKeys = Object.assign({}, cm.getOption('extraKeys') || {}, {
      'Ctrl-F': 'findPersistent',
      'Cmd-F': 'findPersistent',
      'F3': 'findPersistentNext',
      'Shift-F3': 'findPersistentPrev',
    })
    cm.setOption('extraKeys', extraKeys)

    if (phrases) {
      cm.setOption('phrases', Object.assign({}, phrases, cm.getOption('phrases') || {}))
    }
  })
})()
