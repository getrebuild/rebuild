/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

const TODO_PAGE_SIZE = 20

class TodoSources extends React.Component {
  render() {
    const list = this.props.sources || []
    const current = this.props.current || ''
    const total = list.reduce((sum, s) => sum + (s.count || 0), 0)

    const item = (key, label, count) => (
      <li key={key} className={current === key ? 'active' : undefined}>
        <a
          href="javascript:;"
          onClick={(e) => {
            e.preventDefault()
            this.props.onSelect(key)
          }}>
          {label} <span className="badge badge-primary">{count}</span>
        </a>
      </li>
    )

    return (
      <React.Fragment>
        {item('', $L('全部'), total)}
        {list.map((s) => item(s.source, s.label, s.count || 0))}
      </React.Fragment>
    )
  }
}

class TodoList extends React.Component {
  render() {
    const items = this.props.items || []
    const loading = this.props.loading
    if (loading && items.length === 0) {
      return (
        <div className="list-nodata">
          <i className="mdi mdi-loading mdi-spin"></i>
          <p>{$L('加载中')}...</p>
        </div>
      )
    }
    if (items.length === 0) {
      return (
        <div className="list-nodata">
          <i className="mdi mdi-format-list-checks"></i>
          <p>{$L('暂无任务')}</p>
        </div>
      )
    }

    const showMore = items.length < (this.props.total || 0) && !this.props.truncated

    return (
      <div className="file-list file-list-striped">
        {items.map((it) => (
          <div key={`${it.source || ''}:${it.id}`} className="file-list-item">
            <div className="detail record-info">
              <div>
                {it.recordId ? (
                  <a
                    href="javascript:;"
                    title={$L('查看记录')}
                    onClick={(e) => {
                      $stopEvent(e)
                      RbViewModal.openView({ id: it.recordId })
                    }}>
                    {it.title || $L('未命名记录')}
                  </a>
                ) : (
                  <span>{it.title || $L('未命名记录')}</span>
                )}
              </div>
              <div className="extras">
                {it.sourceLabel && <span>{it.sourceLabel}</span>}
                {it.subtitle && <span>{it.subtitle}</span>}
              </div>
              {it.description && <div className="text-muted small mt-1">{it.description}</div>}
            </div>
            <div className="info w-auto">
              {it.time && (
                <span className="mr-2">
                  <DateShow date={it.time} />
                </span>
              )}
              {it.badge && it.badge[0] && (
                <span className={`badge badge-${it.badge[1] || 'warning'}`}>{it.badge[0]}</span>
              )}
              {this._ops(it)}
            </div>
          </div>
        ))}
        {showMore && (
          <div className="text-center mt-4 pb-4">
            <a
              href="javascript:;"
              className="show-more-pill"
              onClick={(e) => {
                $stopEvent(e)
                this.props.onMore()
              }}>
              {$L('显示更多')}
            </a>
          </div>
        )}
        {!showMore && (
          <div className="mt-6" style={{ paddingBottom: 7 }}>
            <div className="loadmore-line">
              <span>
                {this.props.truncated
                  ? $L('仅显示部分任务，更多请到对应来源查看')
                  : $L('已显示全部')}
              </span>
            </div>
          </div>
        )}
      </div>
    )
  }

  _ops(item) {
    const acting = !!this.props.acting
    const actions = item.actions || []
    return actions.map((act) => {
      if (act.options && act.options.length > 0) {
        return (
          <React.Fragment key={act.action}>
            {act.options.map((opt) => (
              <button
                key={opt.value}
                type="button"
                className="btn btn-light btn-sm ml-1"
                title={act.label}
                disabled={acting}
                onClick={() => this.props.onAction(item, act, { target: opt.value })}>
                {$L('选择')} {opt.label}
              </button>
            ))}
          </React.Fragment>
        )
      }
      return (
        <button
          key={act.action}
          type="button"
          className={`btn ${act.style === 'primary' ? 'btn-primary' : 'btn-light'} btn-sm ml-1`}
          disabled={acting}
          onClick={() => this.props.onAction(item, act, null)}>
          {act.label}
        </button>
      )
    })
  }
}

class TodoCommentDlg extends RbAlert {
  state = { comment: '', submitting: false }

  renderContent() {
    return (
      <div>
        {this.props.title && <h5 className="mt-0 mb-2">{this.props.title}</h5>}
        {this.props.message && <div className="text-muted mb-2">{this.props.message}</div>}
        <textarea
          className="form-control form-control-sm"
          rows="3"
          autoFocus
          value={this.state.comment}
          onChange={(e) => this.setState({ comment: e.target.value })}
        />
        <div className="mt-3">
          <button
            type="button"
            className="btn btn-secondary btn-space"
            disabled={this.state.submitting}
            onClick={() => this.hide()}>
            {$L('取消')}
          </button>
          <button
            type="button"
            className="btn btn-danger btn-space"
            disabled={this.state.submitting}
            onClick={() => this._submit()}>
            {this.props.submitText || $L('确定')}
          </button>
        </div>
      </div>
    )
  }

  _submit() {
    if (this.state.submitting) return
    const cb = this.props.onDone
    this.setState({ submitting: true }, () => {
      typeof cb === 'function' && cb(this.state.comment, () => this.hide())
    })
  }
}

$(document).ready(function () {
  const state = {
    sources: [],
    currentSource: '',
    sourceLabel: '',
    items: [],
    total: 0,
    loading: true,
    acting: false,
    truncated: false,
    pageNo: 1,
    reqSeq: 0,
  }

  function updateTitle() {
    const title = state.currentSource ? state.sourceLabel || '' : $L('全部')
    $('#todoSourceTitle').text(title)
  }

  function renderSources() {
    renderRbcomp(
      <TodoSources sources={state.sources} current={state.currentSource} onSelect={selectSource} />,
      'todoSources',
    )
  }

  function renderList() {
    renderRbcomp(
      <TodoList
        loading={state.loading}
        acting={state.acting}
        items={state.items}
        total={state.total}
        truncated={state.truncated}
        onAction={handleAction}
        onMore={() => {
          if (state.loading) return
          loadItems(false)
        }}
      />,
      'todoList',
    )
  }

  function loadSources() {
    $.get('/todo/sources', (res) => {
      state.sources = (res && res.data) || []
      renderSources()
    }).fail(() => renderSources())
  }

  function loadItems(reset) {
    if (reset !== false) {
      state.pageNo = 1
      state.items = []
      state.total = 0
      state.truncated = false
    }
    state.loading = true
    renderList()

    const pageNo = reset === false ? state.pageNo + 1 : 1
    const reqSeq = ++state.reqSeq
    const url = `/todo/items?source=${encodeURIComponent(state.currentSource)}&pageNo=${pageNo}&pageSize=${TODO_PAGE_SIZE}`
    $.get(url, (res) => {
      if (reqSeq !== state.reqSeq) return
      state.loading = false
      if (res.error_code === 0) {
        const data = res.data || {}
        const items = data.items || []
        state.pageNo = pageNo
        state.items = pageNo === 1 ? items : state.items.concat(items)
        state.total = data.total || 0
        state.truncated = !!data.truncated
        if (state.currentSource) state.sourceLabel = data.label || state.sourceLabel
        updateTitle()
      } else {
        RbHighbar.error(res.error_msg || $L('加载失败'))
      }
      renderList()
    }).fail(() => {
      if (reqSeq !== state.reqSeq) return
      state.loading = false
      renderList()
    })
  }

  function selectSource(source) {
    if (state.currentSource === source) return
    state.currentSource = source
    const found = state.sources.find((s) => s.source === source)
    state.sourceLabel = found ? found.label : ''
    updateTitle()
    renderSources()
    loadItems()
  }

  function handleAction(item, act, extra) {
    const submit = (params, onClose) => {
      if (state.acting) {
        onClose && onClose()
        return
      }
      state.acting = true
      renderList()
      const finish = (okMsg, errMsg) => {
        state.acting = false
        onClose && onClose()
        if (okMsg) RbHighbar.success(okMsg)
        if (errMsg) RbHighbar.error(errMsg)
        loadItems()
        loadSources()
      }
      $.post(
        '/todo/action',
        JSON.stringify({ source: item.source, id: item.id, action: act.action, ...(params || {}) }),
        (res) => {
          if (res.error_code === 0) finish($L('操作已提交'), null)
          else finish(null, res.error_msg || $L('操作失败'))
        },
      ).fail(() => {
        state.acting = false
        onClose && onClose()
        RbHighbar.error($L('网络请求失败，请稍后重试'))
        renderList()
      })
    }

    if (act.options && act.options.length > 0) {
      submit(extra || {})
      return
    }
    if (act.needComment) {
      renderRbcomp(
        <TodoCommentDlg
          title={act.label}
          message={act.confirm || ''}
          submitText={act.label}
          onDone={(comment, close) => submit({ comment: comment }, close)}
        />,
      )
      return
    }
    if (act.confirm) {
      RbAlert.create(act.confirm, {
        type: act.action === 'reject' ? 'danger' : 'primary',
        confirmText: act.label,
        confirm: function () {
          this.hide()
          submit({})
        },
      })
      return
    }
    submit({})
  }

  $('#todoRefresh').on('click', function () {
    loadSources()
    loadItems()
  })

  loadSources()
  loadItems()
})
