/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

/**
 * AI 回复 Markdown 渲染前修复。
 * 处理模型常见的格式错乱：围栏与标题/正文粘连、语言与正文粘连、表格分隔行列数不一致、
 * Mermaid 图表头与首节点粘连，以及标题、列表、链接与正文粘连等。
 */
const FixMd = {
  GATE: '[。！？；：，、!?:,\\-]\\s*',
  FENCE_LANGS:
    'javascript|typescript|dockerfile|powershell|plaintext|makefile|markdown|mermaid|echarts|golang|python|kotlin|script|shell|swift|bash|html|java|json|yaml|xml|css|scss|less|ruby|rust|php|vue|jsx|tsx|sql|toml|diff|text|ini|htm|cpp|py|js|ts|cs|go|rb|sh|md',
  RE_FENCE_ANY: /`{3,}|~{3,}/,
  RE_FENCE_HEAD: /^([ \t]*)(`{3,}|~{3,})([\s\S]*)$/,
  RE_FENCE_TAIL: /^(`{3,}|~{3,})([\s\S]*)$/,
  RE_FENCE_SELF_CLOSE: /^(.*?)[ \t]*(`{3,}|~{3,})\s*$/,
  RE_FENCE_MERMAID: /^\s*(?:`{3,}|~{3,})\s*mermaid\b/i,
  RE_HEADING: /^#{1,6}\s/,
  RE_LIST: /^(?:[-*+]|\d{1,3}\.)\s/,
  RE_TABLE_LINE: /^\|.+\|$/,
  RE_SEP_PART: /\|(?:\s*:?-{3,}:?\s*\|)+/,
  RE_MERMAID_SPLIT: /(\]|\)|\}|[A-Za-z_]\w*)[ \t]+(?=[A-Za-z_]\w*(?:[ \t]*[[({][^\])}]*[\])}])?[ \t]*(?:-->|---|-.->|-.-|<-->|==>|===|--x|--o|~~~))/g,
  RE_MERMAID_NODE: /([^>\-~|\s])[ \t]+(?=[A-Za-z_]\w*[ \t]*[[({])/g,
  RE_MERMAID_END: /([^>\-~|\s])[ \t]+(?=end\b)/g,
  RE_MERMAID_EDGE_TAIL: /(?:-{2,}>|-\.->|={2,}>|<-->|-\.-|--x|--o|==x|==o|~~~|---)\s*$|\|[^|\n]*\|\s*$/,
  RE_MERMAID_ARROW_HEAD: /^\s*(?:-{2,}>|-\.->|={2,}>|<-->|-\.-|--x|--o|==x|==o|~~~|---)/,
  RE_MERMAID_SUBGRAPH_BEFORE: /(\S)[ \t]+(?=subgraph\b)/g,
  RE_MERMAID_SUBGRAPH_AFTER: /(\bsubgraph)(?=[^\s[({])/g,
  RE_MERMAID_COMMENT: /(\S)[ \t]+(%%.*)$/,
  RE_MERMAID_DIR: /^(\s*(?:flowchart|graph)[ \t]+(?:TB|TD|BT|RL|LR))(?=[^\s])/,
  // 无标点分隔的粘连（模型漏掉换行）。\uE001 为链接占位符后缀，保证链接后的列表/标题标记仍可识别
  RE_INLINE_HEADING: /([^#\s])(#{2,6})(?=[A-Za-z\u4e00-\u9fa5\*]|[ \t])/g,
  RE_INLINE_OL: /([\u4e00-\u9fa5\uE001])(\d{1,3}\.)[ \t]*(?=[^\d\s])/g,
  RE_INLINE_UL: /([A-Za-z0-9%)\]\u4e00-\u9fa5\uE001])([-*])[ \t]+(?=\S)/g,
  RE_INLINE_UL_PLUS: /([\u4e00-\u9fa5)\]\uE001])(\+)[ \t]+(?=\S)/g,
  // 无空格的裸列表标记（如「-甲-乙」），仅处理 - 与 +，不含 *（易与强调混淆）
  RE_BARE_UL_HEAD: /^-(?=[A-Za-z\u4e00-\u9fa5])/,
  RE_BARE_UL: /([\u4e00-\u9fa5，。！？；：、）)”』】」\uE001])(-)(?=[A-Za-z\u4e00-\u9fa5])/g,
  RE_BARE_UL_PLUS_HEAD: /^\+(?=[A-Za-z\u4e00-\u9fa5])/,
  RE_BARE_UL_PLUS: /([\u4e00-\u9fa5，。！？；：、）)”』】\uE001])(\+)(?=[A-Za-z\u4e00-\u9fa5])/g,
  RE_BARE_UL_PLUS_WIDE: /([A-Za-z0-9%)\]])(\+)(?=[A-Za-z\u4e00-\u9fa5])/g,
  RE_BARE_UL_PUNCT: /[，。！？；：、）)”』】」\uE001]-[A-Za-z\u4e00-\u9fa5]/,
  RE_BARE_UL_PLUS_PUNCT: /[，。！？；：、）)”』】\uE001]\+(?=[A-Za-z\u4e00-\u9fa5])/,
  RE_SPACED_UL: /([\u4e00-\u9fa5，。！？；：、）)”』】\uE001])[ \t]+([-*+]|\d{1,3}\.)[ \t]+(?=[A-Za-z\u4e00-\u9fa5])/g,
  RE_OL_RUN: /(\d{1,3})\.(?=[ \t]*[^\d\s])/g,
  RE_LIST_TAIL: /^((?:[-*+]|\d{1,3}\.)\s+.+?)((?:你可以直接告诉我|如需了解更多|如需进一步|如有疑问|欢迎随时|你确认[^，。\n]{0,15}后(?=[，,。]))[^]*)$/,
  RE_URL_UL: /(https?:\/\/[!-~]+?)([-*+])(?=[\u4e00-\u9fa5])/g,
  RE_URL_CJK: /(https?:\/\/[!-~]+?)(?=[\u4e00-\u9fa5])/g,
  RE_LINE_PREFIX: /^[ \t>]/,
  RE_LINE_INDENT: /^\s/,
  RE_HEADING_TEXT: /^(#{1,6})[ \t]+(.+)$/,
  RE_CJK_DUP: /([\u4e00-\u9fa5]{2,8})\1/g,

  fix(md) {
    if (!md) return md
    md = FixMd.normalizeFences(md)

    const out = []
    for (const seg of FixMd.splitFence(md.split(/\r?\n/))) {
      if (seg.fence) {
        out.push(...FixMd.fixMermaid(seg.lines))
      } else {
        // 先整体保护链接，避免 URL 中的中文/短横线被列表规则截断
        const links = []
        const lines = seg.lines.map((line) => FixMd.protectLinks(line, links))
        out.push(...FixMd.ensureBlank(FixMd.alignTableSep(FixMd.unstickTable(FixMd.unstickInline(lines))))
          .map((line) => FixMd.restoreLinks(line, links)))
      }
    }
    md = out.join('\n')

    return md
  },

  // 用占位符保护 Markdown 链接/图片/自动链接，防止其中文路径与短横线被后续规则误拆
  protectLinks(line, store) {
    let out = ''
    let i = 0
    while (i < line.length) {
      const open = line.indexOf('[', i)
      const angle = line.indexOf('<http', i)

      if (angle >= 0 && (open < 0 || angle < open)) {
        const end = line.indexOf('>', angle)
        if (end > angle) {
          out += line.slice(i, angle) + FixMd.linkToken(line.slice(angle, end + 1), store)
          i = end + 1
          continue
        }
      }

      if (open < 0) {
        out += line.slice(i)
        break
      }

      const close = line.indexOf(']', open + 1)
      if (close < 0 || line[close + 1] !== '(') {
        out += line.slice(i, open + 1)
        i = open + 1
        continue
      }

      // 链接目标可能含成对括号，按层级找到真正的右括号
      let depth = 1
      let j = close + 2
      while (j < line.length && depth > 0) {
        if (line[j] === '(') depth++
        else if (line[j] === ')') depth--
        j++
      }
      if (depth !== 0) {
        out += line.slice(i)
        break
      }

      const start = open > 0 && line[open - 1] === '!' ? open - 1 : open
      out += line.slice(i, start) + FixMd.linkToken(line.slice(start, j), store)
      i = j
    }
    return out
  },

  linkToken(text, store) {
    const token = '\uE000' + store.length + '\uE001'
    store.push(text)
    return token
  },

  restoreLinks(line, store) {
    if (!store.length) return line
    return line.replace(/\uE000(\d+)\uE001/g, (m, i) => store[Number(i)] || m)
  },

  fenceInfo(line) {
    const m = FixMd.RE_FENCE_HEAD.exec(String(line == null ? '' : line))
    return m ? { indent: m[1].length, mark: m[2], rest: m[3] } : null
  },

  fenceLang(tail) {
    const t = String(tail || '')
      .replace(/^[ \t]+/, '')
      .toLowerCase()
    for (const lang of FixMd.FENCE_LANG_ARR) {
      if (t.startsWith(lang)) return lang
    }
    return ''
  },

  normalizeFences(md) {
    const lines = md.split(/\r?\n/)
    const n = lines.length
    // 行中围栏只有后面存在同字符闭合围栏时才拆分，避免把正文里的 ``` 误判为代码块
    const closeTick = new Array(n).fill(false)
    const closeTilde = new Array(n).fill(false)
    let tick = false
    let tilde = false
    for (let i = n - 1; i >= 0; i--) {
      closeTick[i] = tick
      closeTilde[i] = tilde
      const info = FixMd.fenceInfo(lines[i])
      if (info && info.indent <= 3 && !info.rest.trim()) {
        if (info.mark[0] === '`') tick = true
        else tilde = true
      }
    }

    const out = []
    let open = null
    for (let i = 0; i < n; i++) {
      const line = lines[i]
      if (open) {
        const info = FixMd.fenceInfo(line)
        if (info && info.indent <= 3 && !info.rest.trim() && info.mark[0] === open.char && info.mark.length >= open.len) {
          out.push(line.replace(/[ \t]+$/, ''))
          open = null
        } else {
          out.push(line)
        }
        continue
      }

      const at = line.search(FixMd.RE_FENCE_ANY)
      if (at < 0) {
        out.push(line)
        continue
      }
      const prefix = line.slice(0, at)
      const indent = prefix.trim() ? 0 : prefix.length
      if (indent > 3) {
        out.push(line)
        continue
      }
      const fm = line.slice(at).match(FixMd.RE_FENCE_TAIL)
      const mark = fm[1]
      const tail = fm[2]
      const lang = FixMd.fenceLang(tail)
      const body = tail.slice(lang.length).replace(/^[ \t]+/, '')
      const midLine = !!prefix.trim()
      const hasClose = mark[0] === '`' ? closeTick[i] : closeTilde[i]

      if (!lang) {
        if (tail.trim()) {
          out.push(line)
          continue
        }
        if (midLine && !hasClose) {
          out.push(line)
          continue
        }
        if (midLine) out.push(prefix.replace(/[ \t]+$/, ''))
        out.push((midLine ? '' : ' '.repeat(indent)) + mark)
        open = { char: mark[0], len: mark.length }
        continue
      }

      const cm = body.match(FixMd.RE_FENCE_SELF_CLOSE)
      const selfClose = cm && cm[2][0] === mark[0] && cm[2].length >= mark.length
      if (midLine && !selfClose && !hasClose) {
        out.push(line)
        continue
      }
      if (midLine) out.push(prefix.replace(/[ \t]+$/, ''))
      out.push((midLine ? '' : ' '.repeat(indent)) + mark + lang)
      if (!body) {
        open = { char: mark[0], len: mark.length }
        continue
      }
      if (selfClose) {
        if (cm[1]) out.push(cm[1])
        out.push(cm[2])
      } else {
        out.push(body)
        open = { char: mark[0], len: mark.length }
      }
    }
    return out.join('\n')
  },

  splitFence(lines) {
    const segs = []
    let cur = { fence: false, lines: [] }
    let open = null
    for (const line of lines) {
      const info = FixMd.fenceInfo(line)
      if (!open) {
        if (info && info.indent <= 3) {
          if (cur.lines.length) segs.push(cur)
          open = { char: info.mark[0], len: info.mark.length }
          cur = { fence: true, lines: [line] }
        } else {
          cur.lines.push(line)
        }
      } else {
        cur.lines.push(line)
        if (info && info.indent <= 3 && !info.rest.trim() && info.mark[0] === open.char && info.mark.length >= open.len) {
          segs.push(cur)
          cur = { fence: false, lines: [] }
          open = null
        }
      }
    }
    if (cur.lines.length) segs.push(cur)
    return segs
  },

  unstickInline(lines) {
    const out = []
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i]

      let segs = [line]
      const firstPipe = line.indexOf('|')
      if (firstPipe > 0) {
        const prefix = line.substring(0, firstPipe)
        const rest = line.substring(firstPipe)
        if (prefix.trim() && FixMd.pipeCount(rest) >= 2 && (FixMd.RE_SEP_PART.test(rest) || FixMd.isSepLine(lines[i + 1]))) {
          segs = [prefix.replace(/\s+$/, ''), rest]
        }
      }

      for (const seg of segs) {
        if (seg.trim().startsWith('|') || seg.includes('<!--')) {
          out.push(seg)
          continue
        }
        let s = seg
          .replace(new RegExp('(' + FixMd.GATE + ')(#{1,6})[ \\t]+(\\S)', 'g'), '$1\n$2 $3')
          .replace(new RegExp('(' + FixMd.GATE + ')(#{1,6})([A-Za-z\\u4e00-\\u9fa5])', 'g'), '$1\n$2 $3')
          .replace(new RegExp('(' + FixMd.GATE + ')([-*+]\\s{1,4}\\S)', 'g'), '$1\n$2')
          .replace(new RegExp('(' + FixMd.GATE + ')(\\d{1,3}\\.\\s{1,4}\\S)', 'g'), '$1\n$2')

        // 顶格行才拆无标点粘连，保留缩进列表与引用块的层级
        if (!FixMd.RE_LINE_PREFIX.test(seg)) {
          s = s
            .replace(FixMd.RE_INLINE_HEADING, (m, prev, hashes, off, str) => {
              // 链接后粘连标题一律拆分；其余仅当标题符后紧跟文字/加粗时拆分（如「响应####服务时间」）
              if (prev === '\uE001') return prev + '\n' + hashes
              const after = str.slice(off + m.length)
              return /^[A-Za-z\u4e00-\u9fa5\*]/.test(after) ? prev + '\n' + hashes : m
            })
            .replace(FixMd.RE_INLINE_OL, FixMd.splitOrderedMarker)
            .replace(FixMd.RE_INLINE_UL, '$1\n$2 ')
            .replace(FixMd.RE_INLINE_UL_PLUS, '$1\n$2 ')
            .replace(FixMd.RE_URL_UL, FixMd.splitUrlUl)
            .replace(FixMd.RE_URL_CJK, FixMd.splitUrlCjk)
          s = s
            .split('\n')
            .map(FixMd.fixHeading)
            .join('\n')
            .split('\n')
            .map(FixMd.fixSpacedList)
            .join('\n')
            .split('\n')
            .map(FixMd.fixBareList)
            .join('\n')
            .split('\n')
            .map(FixMd.splitListTail)
            .join('\n')
            .split('\n')
            .map(FixMd.splitOrderedRun)
            .join('\n')
        }

        s = s.split('\n').map(FixMd.unstickHeading).join('\n')
        out.push(...s.split('\n'))
      }
    }
    return out
  },

  // 有序列表标记：只拆 CJK 后的「数字.」，排除 V4.5、GPL-3.0 等小数及图1./步骤1. 等编号
  splitOrderedMarker(m, ch, num, off, str) {
    const start = str.lastIndexOf('\n', off) + 1
    const col = off - start
    const inList = /^(?:[-*+]|\d{1,3}\.)\s/.test(str.slice(start, off))
    const caption = /(?:步骤|[第图表例式])$/.test(str.slice(Math.max(0, off - 1), off + 1))
    return !caption && (col >= 6 || inList || ch === '\uE001') ? ch + '\n' + num + ' ' : m
  },

  // 标题空格与标题后粘连的「键：值」列表项。仅处理无空格的标题（如「####服务时间-服务时间：」），
  // 已是「#### 标题」的规范写法不拆，避免误伤「#### 系统配置管理-权限设置：操作手册」
  fixHeading(line) {
    const glue = /^(#{1,6})(?!#)(?!\s)([^\n-]{6,30})-([A-Za-z\u4e00-\u9fa5][^\n]*[：:，,][^\n]*)$/.exec(line)
    if (glue) return glue[1] + ' ' + glue[2] + '\n- ' + glue[3]

    line = line.replace(/^(#{1,6})(?!#)(?=[A-Za-z\u4e00-\u9fa5\[\uE000*])/, '$1 ')
    const hm = /^(#{1,6})\s+(.+)$/.exec(line)
    if (!hm) return line

    // 标题内联了「标题-要点：说明-要点：说明」列表时，拆出标题与列表项
    const parts = hm[2].replace(FixMd.RE_BARE_UL, '$1\n- ').split('\n')
    if (parts.length >= 3 && parts[0].length <= 20
      && parts.slice(1).every((s) => s.indexOf('：') >= 0 || s.indexOf(':') >= 0)) {
      return hm[1] + ' ' + parts.join('\n')
    }
    return line
  },

  // URL 后紧跟中文时，仅在中文明前不是 URL 字符、且 URL 不以 / 或 - 结尾时拆分，
  // 避免把「/2608-客户服务指南.md」「/中文」这类地址截断
  splitUrlUl(m, url, mark, off, str) {
    if (/^\[[^\]\n]+\]:[ \t]/.test(str)) return m
    let j = off + url.length + 1
    while (j < str.length && /[\u4e00-\u9fa5]/.test(str[j])) j++
    if (j < str.length && /[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%\-]/.test(str[j])) return m
    if (/[/-]$/.test(url)) return m
    // URL 已含路径时，连字符更可能是地址的一部分（如「/index-中文」），不拆
    const rest = url.replace(/^https?:\/\/[^/]+/i, '')
    if (rest.indexOf('/') >= 0) return m
    return url + '\n' + mark + ' '
  },

  splitUrlCjk(m, url, off, str) {
    if (/^\[[^\]\n]+\]:[ \t]/.test(str)) return m
    let j = off + url.length
    while (j < str.length && /[\u4e00-\u9fa5]/.test(str[j])) j++
    if (j < str.length && /[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%\-]/.test(str[j])) return m
    if (/[/-]$/.test(url)) return m
    return url + '\n'
  },

  // 带空格的列表标记粘连（如「- 甲 - 乙」），需列表上下文或连续出现；标题与有序列表项整行保留
  fixSpacedList(line) {
    if (/^#{1,6}\s/.test(line) || /^\d{1,3}\.[ \t]+/.test(line)) return line

    const listHead = /^(?:[-*+]|\d{1,3}\.)[ \t]+/.test(line)
    let count = 0
    let tokenSplit = false
    const out = line.replace(FixMd.RE_SPACED_UL, (m, ch, mk, off, str) => {
      const head = str.slice(Math.max(0, off - 4), off + 1)
      if (/(?:步骤|[第图表例式])\s*$/.test(head)) return m
      count++
      if (ch === '\uE001') tokenSplit = true
      return ch + '\n' + mk + ' '
    })
    return listHead || count >= 2 || tokenSplit ? out : line
  },

  // 无空格裸列表标记：行首或连续出现时拆分，单个且无标点上下文时保持原样
  fixBareList(line) {
    // 规范标题、有序列表项整行保留，不把其中的连字符当无序列表标记
    if (/^#{1,6}\s/.test(line) || /^\d{1,3}\.[ \t]+/.test(line)) return line

    // 「2.说明」缺少空格不会被识别为有序列表项
    if (/^\d{1,3}\.(?=[^\s\d])/.test(line)) line = line.replace(/^(\d{1,3})\./, '$1. ')

    const plusHead = FixMd.RE_BARE_UL_PLUS_HEAD.test(line)
    const listPlus = /^\+[ \t]/.test(line)
    const listHead = /^(?:[-*+]|\d{1,3}\.)[ \t]+/.test(line)
    const hasHead = FixMd.RE_BARE_UL_HEAD.test(line) || plusHead
    const ulCount = (line.match(FixMd.RE_BARE_UL) || []).length
    const plusCount = (line.match(FixMd.RE_BARE_UL_PLUS) || []).length
    const punct = FixMd.RE_BARE_UL_PUNCT.test(line)
    const plusPunct = FixMd.RE_BARE_UL_PLUS_PUNCT.test(line)
    let s = line
    if (hasHead) {
      s = s.replace(FixMd.RE_BARE_UL_HEAD, '- ').replace(FixMd.RE_BARE_UL_PLUS_HEAD, '+ ')
    }
    if (punct || ((hasHead || ulCount >= 2) && FixMd.canSplitBareUlRun(line))) {
      s = s.replace(FixMd.RE_BARE_UL, '$1\n- ')
    } else if ((listHead || hasHead) && ulCount === 1) {
      // 单个粘连项仅在「长前缀 + 带句读/较长的后续内容」形态下拆分，
      // 避免误伤「客户-供应商：」「华东区域销售管理部门-上海分公司」等复合词
      s = s.replace(FixMd.RE_BARE_UL, (m, prev, dash, off, str) => {
        const prefix = str.slice(0, off + prev.length).replace(/^(?:[-*+]|\d{1,3}\.)[ \t]+/, '')
        const tail = str.slice(off + 2)
        if (prefix.length < 10) return m
        if (/^[^：:\n]{1,30}[：:]/.test(tail.trim())) return prev + '\n- '
        return prefix.length >= 20 && (tail.length > 12 || /[：:，,]/.test(tail)) ? prev + '\n- ' : m
      })
    }
    // + 号只在连续出现、紧跟标点或行首为 + 列表时拆分，避免误伤「主+备」这类正文
    if (plusCount >= 2 || plusPunct || plusHead) {
      s = s.replace(FixMd.RE_BARE_UL_PLUS, '$1\n+ ')
    }
    if (plusHead || listPlus) s = s.replace(FixMd.RE_BARE_UL_PLUS_WIDE, '$1\n+ ')
    return s
  },

  // 判断一行内多个裸连字符是否更像列表项而非复合词：
  // 每段要么是「键：值」，要么是无句读的短词；任一段不满足（如「客户-供应商管理，华东-上海」）则整体不拆
  canSplitBareUlRun(line) {
    const re = new RegExp(FixMd.RE_BARE_UL.source, 'g')
    const positions = []
    let m
    while ((m = re.exec(line))) positions.push(m.index + m[1].length)
    if (!positions.length) return false

    // 首个连字符前的列表项过短时，更像「客户端-供应商管理」这类复合词
    const first = line.slice(0, positions[0]).replace(/^(?:[-*+]|\d{1,3}\.)[ \t]+/, '').trim()
    if (first.length < 4) return false

    for (let i = 0; i < positions.length; i++) {
      const start = positions[i] + 1
      const end = i + 1 < positions.length ? positions[i + 1] : line.length
      const seg = line.slice(start, end).trim()
      if (!seg) return false
      if (/^[^：:\n]{1,30}[：:]/.test(seg)) continue
      if (/[，。！？；：]/.test(seg)) return false
    }
    return true
  },

  // 列表项末尾粘连的收尾句
  splitListTail(line) {
    return line.replace(FixMd.RE_LIST_TAIL, '$1\n$2')
  },

  // 连续编号的有序列表粘连（如「1. 甲 2. 乙」），需序号连续才拆分，避免误伤版本号/小数
  splitOrderedRun(line) {
    const ms = []
    let m
    FixMd.RE_OL_RUN.lastIndex = 0
    while ((m = FixMd.RE_OL_RUN.exec(line))) {
      const at = m.index
      if (at > 0 && (/\d/.test(line[at - 1]) || line[at - 1] === '.')) continue
      const head = line.slice(Math.max(0, at - 4), at)
      if (/(?:步骤|[第图表例式])\s*$/.test(head)) continue
      ms.push({ at, num: parseInt(m[1], 10) })
    }
    if (ms.length < 2) return line
    for (let i = 1; i < ms.length; i++) {
      if (ms[i].num !== ms[i - 1].num + 1) return line
    }

    let out = line
    for (let i = ms.length - 1; i >= 1; i--) {
      const at = ms[i].at
      out = out.slice(0, at).replace(/[ \t]+$/, '') + '\n' + out.slice(at)
    }
    const first = ms[0].at
    if (out.slice(0, first).trim()) {
      out = out.slice(0, first).replace(/[ \t]+$/, '') + '\n' + out.slice(first)
    }
    return out.replace(/(^|\n)(\d{1,3}\.)(?=[^\s\d])/g, '$1$2 ')
  },

  // 标题与正文/子标题粘连且无分隔符时，按相邻重复词拆分（如「具体差异差异的核心是」）
  unstickHeading(line) {
    const m = FixMd.RE_HEADING_TEXT.exec(line)
    if (!m || m[2].length < 20) return line

    FixMd.RE_CJK_DUP.lastIndex = 0
    let d
    while ((d = FixMd.RE_CJK_DUP.exec(m[2]))) {
      if (d.index > 1 && d.index <= 30) {
        const cut = d.index + d[1].length
        return m[1] + ' ' + m[2].slice(0, cut) + '\n' + m[2].slice(cut)
      }
    }
    return line
  },

  unstickTable(lines) {
    const out = []
    for (let i = 0; i < lines.length; i++) out.push(...FixMd.tableLine(lines[i], lines[i + 1]).split('\n'))
    return out
  },

  // 分隔行列数与表头不一致时 marked 不识别表格，按表头列数重写分隔行
  alignTableSep(lines) {
    const PH = '\u0001'
    const out = []
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i]
      const prev = i > 0 ? String(lines[i - 1]).trim() : ''
      if (FixMd.isSepLine(line) && FixMd.RE_TABLE_LINE.test(prev) && !FixMd.isSepLine(prev)) {
        const cols = FixMd.pipeCount(prev.split('\\|').join(PH)) - 1
        const cells = String(line).trim().split('\\|').join(PH).split('|').slice(1, -1)
        if (cols >= 2 && cells.length !== cols) {
          const fixed = []
          for (let k = 0; k < cols; k++) fixed.push(cells[k] === undefined ? ' --- ' : cells[k])
          out.push(('|' + fixed.join('|') + '|').split(PH).join('\\|'))
          continue
        }
      }
      out.push(line)
    }
    return out
  },

  tableLine(line, nextLine) {
    const t = String(line || '').trim()
    if (!FixMd.RE_TABLE_LINE.test(t) || t.includes('<!--')) return line

    const PH = '\u0001'
    const s = t.replace(/\\\|/g, PH)
    if (FixMd.pipeCount(s) < 3) return line

    if (s.indexOf('||') !== -1) {
      const rows = s.split('||').map((r, k, arr) => {
        let row = r
        if (k > 0 && !row.startsWith('|')) row = '|' + row
        if (k < arr.length - 1 && !row.endsWith('|')) row += '|'
        return row
      })
      if (rows.some(FixMd.isSepLine) || FixMd.RE_SEP_PART.test(s)) {
        return rows.join('\n').split(PH).join('\\|')
      }
      return line
    }

    const sepPart = s.match(FixMd.RE_SEP_PART)
    let cols = 0
    if (sepPart) cols = FixMd.pipeCount(sepPart[0]) - 1
    else if (FixMd.isSepLine(nextLine)) cols = FixMd.pipeCount(nextLine) - 1
    if (cols > 0) {
      const cells = s.split('|').slice(1, -1)
      if (cells.length > cols && cells.length % cols === 0) {
        const rows = []
        for (let k = 0; k < cells.length; k += cols) rows.push('|' + cells.slice(k, k + cols).join('|') + '|')
        if (rows.some(FixMd.isSepLine)) return rows.join('\n').split(PH).join('\\|')
      }
    }
    return line
  },

  joinBrokenEdge(lines) {
    const out = []
    for (let i = 0; i < lines.length; i++) {
      let line = lines[i]
      while (i + 1 < lines.length) {
        const t = line.trim()
        const next = lines[i + 1].trim()
        if (!t || !next || next.startsWith('%%')) break
        if (!FixMd.RE_MERMAID_EDGE_TAIL.test(t) && !FixMd.RE_MERMAID_ARROW_HEAD.test(next)) break
        line = t + ' ' + next
        i++
      }
      out.push(line)
    }
    return out
  },

  fixMermaid(lines) {
    if (!lines.length || !FixMd.RE_FENCE_MERMAID.test(lines[0])) return lines
    lines = FixMd.joinBrokenEdge(lines)
    const out = [lines[0]]
    let dirFixed = false
    for (let i = 1; i < lines.length; i++) {
      let l = lines[i]
      if (!dirFixed && l.trim()) {
        l = l.replace(FixMd.RE_MERMAID_DIR, '$1\n')
        dirFixed = true
      }
      l = l
        .replace(FixMd.RE_MERMAID_COMMENT, '$1\n$2')
        .replace(FixMd.RE_MERMAID_SUBGRAPH_BEFORE, '$1\n')
        .replace(FixMd.RE_MERMAID_SUBGRAPH_AFTER, '$1 ')
        .replace(FixMd.RE_MERMAID_SPLIT, '$1\n')
        .replace(FixMd.RE_MERMAID_NODE, '$1\n')
        .replace(FixMd.RE_MERMAID_END, '$1\n')
      out.push(...l.split('\n'))
    }
    return out
  },

  ensureBlank(lines) {
    const out = []
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i]
      const t = line.trim()
      if (out.length > 0 && t !== '') {
        const prev = out[out.length - 1].trim()
        if (FixMd.isBlockStart(t, lines[i + 1])) {
          const sameKind = (t.startsWith('|') && prev.startsWith('|')) || (FixMd.RE_LIST.test(t) && FixMd.RE_LIST.test(prev)) || (FixMd.RE_HEADING.test(t) && FixMd.RE_HEADING.test(prev))
          if (prev !== '' && !sameKind) out.push('')
        } else if (prev !== '' && FixMd.RE_LIST.test(prev) && !FixMd.RE_LINE_INDENT.test(line)) {
          // 顶格正文紧跟列表项时另起段落，避免被当作列表项懒续行
          out.push('')
        }
      }
      out.push(line)
    }
    return out
  },

  isBlockStart(t, nextLine) {
    if (FixMd.RE_HEADING.test(t) || FixMd.RE_LIST.test(t)) return true
    return FixMd.RE_TABLE_LINE.test(t) && !FixMd.isSepLine(t) && FixMd.isSepLine(nextLine)
  },

  pipeCount(s) {
    return (String(s || '').match(/\|/g) || []).length
  },

  isSepLine(line) {
    return /^\s*\|(?:\s*:?-{3,}:?\s*\|)+\s*$/.test(String(line || ''))
  },
}

FixMd.FENCE_LANG_ARR = FixMd.FENCE_LANGS.split('|').sort((a, b) => b.length - a.length)

window.FixMd = FixMd
