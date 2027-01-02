/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

/* global AfxTraceDlg, AiflowPickRouteDlg, AiflowRejectDlg */

const TODO_PAGE_SIZE = 20

function todoActionLabel(act) {
  const isReview = act.waitKind === 2
  if (act.action === 'confirm') return isReview ? $L('认可执行') : $L('确认执行')
  if (act.action === 'reject') return isReview ? $L('驳回重做') : $L('驳回')
  if (act.action === 'pick-route') return $L('选择去向')
  return act.label
}

class TodoSources extends React.Component {
  render() {
    const list = this.props.sources || []
    const current = this.props.current || ''
    const total = list.reduce((sum, s) => sum + (s.count || 0), 0)

    const item = (key, label, count) => (
      <li key={key} className={current === key ? 'active' : undefined}>
        <a
          href={`#!/Type/${key}`}
          onClick={(e) => {
            $stopEvent(e)
            this.props.onSelect(key)
          }}>
          {label}
          <span className="badge badge-primary">{count}</span>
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
          <p>{this.props.done ? $L('暂无已处理任务') : $L('暂无任务')}</p>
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
                    href="#/View"
                    title={$L('查看记录')}
                    onClick={(e) => {
                      $stopEvent(e)
                      RbViewModal.openView({ id: it.recordId })
                    }}>
                    {it.title}
                  </a>
                ) : (
                  <span>{it.title}</span>
                )}
              </div>
              <div className="extras">
                {it.entityName && <span>{it.entityName}</span>}
                {it.sourceLabel && <span>{it.sourceLabel}</span>}
                {it.subtitle && <span>{it.subtitle}</span>}
                {it.description && (
                  <span className="text-dark" title={it.description}>
                    {it.description}
                  </span>
                )}
              </div>
            </div>
            <div className="info w-auto">
              {it.time && (
                <span className="mr-3">
                  <DateShow date={it.time} />
                </span>
              )}
              {it.badge && it.badge[0] && (
                <span className={`badge badge-${it.badge[1] || 'warning'}`} title={it.badge[2]}>
                  {it.badge[0]}
                </span>
              )}
              {it.source === 'aiflow' && (it.instanceId || it.id) && (
                <button
                  type="button"
                  className="btn btn-link btn-sm ml-2"
                  onClick={(e) => {
                    $stopEvent(e)
                    this.props.onTrace(it)
                  }}>
                  {$L('详情')}
                </button>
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
              <span>{this.props.truncated ? $L('仅显示部分任务，更多请到对应来源查看') : $L('已显示全部')}</span>
            </div>
          </div>
        )}
      </div>
    )
  }

  _ops(item) {
    const acting = !!this.props.acting
    const actions = item.actions || []
    if (actions.length === 0) return null

    return actions.map((act) => {
      return (
        <button
          key={act.action}
          type="button"
          className={`btn ${act.style === 'primary' ? 'btn-light' : 'btn-light'} btn-sm ml-2`}
          disabled={acting}
          onClick={() => this.props.onAction(item, act, null)}>
          {todoActionLabel(act)}
        </button>
      )
    })
  }
}

$(document).ready(function () {
  const state = {
    sources: [],
    currentSource: '',
    showDone: false,
    items: [],
    total: 0,
    loading: true,
    acting: false,
    truncated: false,
    pageNo: 1,
    reqSeq: 0,
  }

  function renderSources() {
    renderRbcomp(<TodoSources sources={state.sources} current={state.currentSource} onSelect={selectSource} />, 'todoSources')
  }

  function renderList() {
    renderRbcomp(
      <TodoList
        loading={state.loading}
        acting={state.acting}
        done={state.showDone}
        items={state.items}
        total={state.total}
        truncated={state.truncated}
        onAction={handleAction}
        onTrace={openTrace}
        onMore={() => {
          if (state.loading) return
          loadItems(false)
        }}
      />,
      'todoList',
    )
  }

  function loadSources() {
    $.get('/todo/sources', { state: state.showDone ? 'done' : '' }, (res) => {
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
    const url = `/todo/items?source=${encodeURIComponent(state.currentSource)}&state=${state.showDone ? 'done' : ''}&pageNo=${pageNo}&pageSize=${TODO_PAGE_SIZE}`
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
    renderSources()
    loadItems()
  }

  function openTrace(it) {
    const instanceId = it.instanceId || it.id
    renderRbcomp(
      <AfxTraceDlg
        readonly
        instance={{
          id: instanceId,
          flowName: it.flowName || '',
          mainRecordLabel: it.title,
          state: it.instanceId ? undefined : 2,
          waitKind: it.waitKind,
          stateContent: it.description,
          currentNodeName: it.currentNodeName,
          startedOn: it.time,
        }}
        traceUrl="/todo/trace"
        traceParams={{ source: it.source, id: instanceId }}
        width={760}
      />,
    )
  }

  function handleAction(item, act) {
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
      $.post('/todo/action', JSON.stringify({ source: item.source, id: item.id, action: act.action, ...(params || {}) }), (res) => {
        if (res.error_code === 0) finish($L('操作已提交'), null)
        else finish(null, res.error_msg || $L('操作失败'))
      }).fail(() => {
        state.acting = false
        onClose && onClose()
        RbHighbar.error($L('网络请求失败，请稍后重试'))
        renderList()
      })
    }

    if (act.options && act.options.length > 0) {
      renderRbcomp(
        <AiflowPickRouteDlg
          message={item.description ? `${item.title} · ${item.description}` : item.title}
          options={act.options.map((o) => ({ value: o.value, label: o.label }))}
          onConfirm={(value, close) => {
            close()
            submit({ target: value })
          }}
        />,
      )
      return
    }
    if (act.action === 'reject') {
      renderRbcomp(<AiflowRejectDlg waitKind={act.waitKind} onDone={(comment, close) => submit({ comment: comment }, close)} />)
      return
    }
    if (act.action === 'confirm') {
      const isReview = act.waitKind === 2
      RbAlert.create(isReview ? $L('认可执行该节点？') : $L('确认执行该节点？'), {
        type: 'primary',
        confirmText: isReview ? $L('认可执行') : $L('确认执行'),
        confirm: function () {
          this.hide()
          submit({})
        },
      })
      return
    }
    submit({})
  }

  $('#todoState').on('change', function () {
    state.showDone = $(this).val() === 'done'
    loadSources()
    loadItems()
  })

  $('#todoRefresh').on('click', function () {
    loadSources()
    loadItems()
  })

  loadSources()
  loadItems()
})
