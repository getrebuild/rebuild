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
  // 无标点分隔的粘连（模型漏掉换行）
  RE_INLINE_HEADING: /(\S)(#{2,6})(?=[A-Za-z\u4e00-\u9fa5])/g,
  RE_INLINE_OL: /([\u4e00-\u9fa5])(\d{1,3}\.)[ \t]*(?=[^\d\s])/g,
  RE_INLINE_UL: /([A-Za-z0-9%)\]\u4e00-\u9fa5])([-*])[ \t]+(?=\S)/g,
  RE_INLINE_UL_PLUS: /([\u4e00-\u9fa5)\]])(\+)[ \t]+(?=\S)/g,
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
      if (seg.fence) out.push(...FixMd.fixMermaid(seg.lines))
      else out.push(...FixMd.ensureBlank(FixMd.alignTableSep(FixMd.unstickTable(FixMd.unstickInline(seg.lines)))))
    }
    md = out.join('\n')

    return md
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
          .replace(/^(#{1,6})(?=[A-Za-z\u4e00-\u9fa5])/, '$1 ')
          .replace(new RegExp('(' + FixMd.GATE + ')(#{1,6})[ \\t]+(\\S)', 'g'), '$1\n$2 $3')
          .replace(new RegExp('(' + FixMd.GATE + ')(#{1,6})([A-Za-z\\u4e00-\\u9fa5])', 'g'), '$1\n$2 $3')
          .replace(new RegExp('(' + FixMd.GATE + ')([-*+]\\s{1,4}\\S)', 'g'), '$1\n$2')
          .replace(new RegExp('(' + FixMd.GATE + ')(\\d{1,3}\\.\\s{1,4}\\S)', 'g'), '$1\n$2')

        // 顶格行才拆无标点粘连，保留缩进列表与引用块的层级
        if (!FixMd.RE_LINE_PREFIX.test(seg)) {
          s = s
            .replace(FixMd.RE_INLINE_HEADING, '$1\n$2 ')
            .replace(FixMd.RE_INLINE_OL, FixMd.splitOrderedMarker)
            .replace(FixMd.RE_INLINE_UL, '$1\n$2 ')
            .replace(FixMd.RE_INLINE_UL_PLUS, '$1\n$2 ')
            .replace(FixMd.RE_URL_UL, '$1\n$2 ')
            .replace(FixMd.RE_URL_CJK, '$1\n')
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
    return !caption && (col >= 6 || inList) ? ch + '\n' + num + ' ' : m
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
