/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// 知识库内容只读查看：左侧目录 + 右侧正文，正文中的 [[页面标题]] 可互相跳转

const _kbTitleToId = {}

const _kbListUrl = location.pathname.indexOf('/admin/integration/aibot-kb') !== -1 ? `${rb.baseUrl}/admin/integration/aibot-kb` : `${rb.baseUrl}/admin/aibot2/kb`

const _kbEscAttr = function (s) {
  return String(s || '')
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
}

const _kbSafeHref = function (href) {
  if (!/^https?:\/\//i.test(href) && !href.startsWith('/')) return null
  try {
    const url = new URL(href, window.location.href)
    if (url.hostname !== window.location.hostname) {
      return `${rb.baseUrl}/commons/url-safe?url=${encodeURIComponent(href)}`
    }
    return href
  } catch (e) {
    return `${rb.baseUrl}/commons/url-safe?url=${encodeURIComponent(href)}`
  }
}

const _kbMarked = new marked.Marked({
  renderer: {
    // 模型生成内容中的原始 HTML 一律转义，防止 XSS
    html({ text }) {
      return $escapeHtml(text)
    },
    link({ href, title, tokens }) {
      const text = this.parser.parseInline(tokens)
      const safeHref = _kbSafeHref(href)
      if (!safeHref) return text
      let out = `<a href="${_kbEscAttr(safeHref)}"`
      if (title) out += ` title="${_kbEscAttr(title)}"`
      out += ` target="_blank" rel="noopener noreferrer">${text}</a>`
      return out
    },
    image({ href, title, text }) {
      const safeHref = _kbSafeHref(href)
      if (!safeHref) return $escapeHtml(text || '')
      let out = `<img src="${_kbEscAttr(safeHref)}" alt="${_kbEscAttr(text)}"`
      if (title) out += ` title="${_kbEscAttr(title)}"`
      return out + '>'
    },
  },
})

// [[页面标题]] 互链。tokenizer 只处理正文，代码块与行内代码不会被改写
_kbMarked.use({
  extensions: [
    {
      name: 'kbPageLink',
      level: 'inline',
      tokenizer(src) {
        if (this.lexer.state.inLink) return
        const m = /^\[\[([^[\]\n]{1,200})\]\]/.exec(src)
        if (!m) return
        return { type: 'kbPageLink', raw: m[0], title: m[1].trim() }
      },
      renderer(token) {
        const pageId = _kbTitleToId[token.title]
        if (!pageId) return $escapeHtml(token.title)
        return `<a href="?page=${encodeURIComponent(pageId)}" class="kb-page-link">${$escapeHtml(token.title)}</a>`
      },
    },
  ],
})

class KbContent extends React.Component {
  constructor(props) {
    super(props)
    this.state = {
      pages: [],
      currentId: null,
      page: null,
      loading: true,
      error: null,
      truncated: false,
    }
    this._reqSeq = 0
    this._staleRetried = false
    this._onPopState = () => {
      const pageId = $urlp('page')
      if (pageId) this._openPage(pageId, false)
      else this._openPage(this._defaultPageId(this.state.pages), false)
    }
  }

  componentDidMount() {
    window.addEventListener('popstate', this._onPopState)
    this._loadPages()
  }

  componentWillUnmount() {
    window.removeEventListener('popstate', this._onPopState)
    this._reqSeq++
  }

  render() {
    const navPages = this.state.pages.filter((p) => p.pageType !== 'INDEX')
    return (
      <div className="row">
        <div className="col-12 col-lg-9 col-xl-10">
          <div className="card shadow-none mb-0">
            <div className="card-body">{this._renderMain()}</div>
          </div>
        </div>
        <div className="col-12 col-lg-3 col-xl-2 mt-3 mt-lg-0 pl-0 kb-content-nav">
          <div className="card shadow-none mb-0">
            <div className="card-header">
              <span>{$L('目录')}</span>
              <small className="text-muted ml-1">({navPages.length})</small>
            </div>
            <div className="list-group list-group-flush">
              {navPages.map((p) => (
                <a
                  key={p.id}
                  href={`?page=${encodeURIComponent(p.id)}`}
                  className={`list-group-item text-truncate${p.id === this.state.currentId ? ' active' : ''}`}
                  title={p.title}
                  onClick={(e) => this._onNavClick(e, p.id)}>
                  {p.title}
                </a>
              ))}
              {!navPages.length && <div className="list-group-item text-muted">{$L('暂无页面')}</div>}
              {this.state.truncated && <div className="list-group-item text-muted">{$L('页面较多，仅显示前 5000 个')}</div>}
            </div>
          </div>
        </div>
      </div>
    )
  }

  _renderMain() {
    const { page, loading, error } = this.state
    if (loading) {
      return (
        <div className="ph-item rb">
          <div className="ph-col-12 p-0">
            <div className="ph-row">
              <div className="ph-col-6 big"></div>
              <div className="ph-col-12"></div>
              <div className="ph-col-10"></div>
              <div className="ph-col-12"></div>
              <div className="ph-col-12"></div>
              <div className="ph-col-8"></div>
            </div>
          </div>
        </div>
      )
    }
    if (error) {
      return (
        <div className="text-center text-muted py-5">
          <p>{error}</p>
          <button className="btn btn-secondary btn-sm" type="button" onClick={() => this._retry()}>
            {$L('重试')}
          </button>
        </div>
      )
    }
    if (!page) {
      return (
        <div className="text-center text-muted py-5">
          <p>{$L('暂无可查看的内容，请先在知识库列表点击「重建」生成内容')}</p>
          <a className="btn btn-secondary btn-sm" href={_kbListUrl}>
            {$L('返回知识库')}
          </a>
        </div>
      )
    }

    return (
      <div>
        <h3 className="mb-2">{page.title}</h3>
        {page.summary ? <p className="text-muted mb-3">{page.summary}</p> : null}
        <div className="markdown-body bg-transparent" onClick={(e) => this._onBodyClick(e)} dangerouslySetInnerHTML={{ __html: _kbMarked.parse(page.content || '') }}></div>
      </div>
    )
  }

  _loadPages(forceDefault) {
    $.get(`/admin/integration/aibot/kb-pages?knowledgeId=${encodeURIComponent(this.props.knowledgeId)}`, (res) => {
      if (res.error_code !== 0) {
        this.setState({ pages: [], loading: false, error: $L('内容加载失败，请稍后重试') })
        return
      }

      const pages = (res.data && res.data.pages) || []
      const truncated = !!(res.data && res.data.truncated)
      Object.keys(_kbTitleToId).forEach((k) => delete _kbTitleToId[k])
      const seen = {}
      pages.forEach((p) => {
        if (seen[p.title]) {
          delete _kbTitleToId[p.title]
          return
        }
        seen[p.title] = true
        _kbTitleToId[p.title] = p.id
      })

      this.setState({ pages: pages, truncated: truncated })
      if (!pages.length) {
        this.setState({ loading: false, page: null, currentId: null })
        return
      }

      const wanted = forceDefault ? null : $urlp('page')
      const exists = wanted && pages.some((p) => p.id === wanted)
      const targetId = exists || (wanted && truncated) ? wanted : this._defaultPageId(pages)
      if (targetId !== wanted) this._replaceUrl(targetId)
      this._openPage(targetId, false)
    }).fail(() => {
      this.setState({ pages: [], loading: false, error: $L('内容加载失败，请稍后重试') })
    })
  }

  _openPage(pageId, push) {
    if (!pageId) {
      this.setState({ loading: false, page: null, currentId: null })
      return
    }
    if (pageId === this.state.currentId && this.state.page) return

    const seq = ++this._reqSeq
    this.setState({ currentId: pageId, loading: true, error: null, page: null })
    if (push) this._pushUrl(pageId)

    const url = `/admin/integration/aibot/kb-page?knowledgeId=${encodeURIComponent(this.props.knowledgeId)}` + `&pageId=${encodeURIComponent(pageId)}`
    $.get(url, (res) => {
      if (seq !== this._reqSeq) return
      if (res.error_code === 0) {
        this._staleRetried = false
        const page = res.data
        this.setState({ page: page, loading: false })
        if (page && page.title) document.title = `${page.title} · ${this.props.knowledgeName}`
        return
      }

      // 知识库重建后旧 pageId 会失效，重新拉取目录并打开最新内容
      if (res.error_code === 404 && !this._staleRetried) {
        this._staleRetried = true
        RbHighbar.create($L('页面已更新，已打开最新内容'))
        this._loadPages(true)
      } else {
        this.setState({ loading: false, error: $L('内容加载失败，请稍后重试') })
      }
    }).fail(() => {
      if (seq !== this._reqSeq) return
      this.setState({ loading: false, error: $L('内容加载失败，请稍后重试') })
    })
  }

  _retry() {
    if (this.state.currentId) this._openPage(this.state.currentId, false)
    else this._loadPages()
  }

  _defaultPageId(pages) {
    const contentPage = (pages || []).find((p) => p.pageType !== 'INDEX')
    if (contentPage) return contentPage.id
    return pages && pages.length ? pages[0].id : null
  }

  _pushUrl(pageId) {
    history.pushState({ page: pageId }, '', `?page=${encodeURIComponent(pageId)}`)
  }

  _replaceUrl(pageId) {
    history.replaceState(history.state, '', `?page=${encodeURIComponent(pageId)}`)
  }

  _onNavClick(e, pageId) {
    if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return
    e.preventDefault()
    this._openPage(pageId, true)
  }

  _onBodyClick(e) {
    const link = e.target.closest ? e.target.closest('a.kb-page-link') : null
    if (!link) return
    e.preventDefault()
    try {
      const pageId = new URL(link.href, window.location.href).searchParams.get('page')
      if (pageId) this._openPage(pageId, true)
    } catch (e2) {
      // ignore
    }
  }
}

$(document).ready(() => {
  const $el = $('#kbContent')
  if (!$el.length) return

  const knowledgeId = $el.attr('data-knowledge-id')
  if (!knowledgeId) return
  const knowledgeName = $el.attr('data-knowledge-name') || ''

  renderRbcomp(<KbContent knowledgeId={knowledgeId} knowledgeName={knowledgeName} />, 'kbContent')
})
