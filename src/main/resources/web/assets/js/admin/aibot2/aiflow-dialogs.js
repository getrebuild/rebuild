/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

/* eslint-disable no-undef */
/* eslint-disable no-unused-vars */

// AI 编排：驳回填写意见弹窗
class AiflowRejectDlg extends RbAlert {
  state = { comment: '', submitting: false }

  renderContent() {
    const isReview = this.props.waitKind === 2
    const title = isReview ? $L('驳回重做') : $L('驳回')
    const message = isReview ? $L('会发给智能体修改后重做') : $L('驳回后流程任务将终止，已保存的业务记录会保留')
    return (
      <div className="pl-3 pr-3 pb-1">
        <h5 className="mt-0 mb-1 text-bold">{title}</h5>
        <div className="text-muted mb-2">{message}</div>
        <textarea className="form-control form-control-sm row2x" autoFocus value={this.state.comment} onChange={(e) => this.setState({ comment: e.target.value })} placeholder={$L('驳回原因')} />
        <div className="mt-3">
          <button type="button" className="btn btn-secondary btn-space" disabled={this.state.submitting} onClick={() => this.hide()}>
            {$L('取消')}
          </button>
          <button type="button" className="btn btn-danger btn-space" disabled={this.state.submitting || !this.state.comment.trim()} onClick={() => this._submit()}>
            {$L('提交驳回')}
          </button>
        </div>
      </div>
    )
  }

  _submit() {
    if (this.state.submitting || !this.state.comment.trim()) return
    const cb = this.props.onDone
    this.setState({ submitting: true }, () => {
      typeof cb === 'function' && cb(this.state.comment.trim(), () => this.hide())
    })
  }
}

// AI 编排：人工选择去向弹窗，候选多时列表内滚动
class AiflowPickRouteDlg extends RbAlert {
  state = { value: this.props.value || '' }

  renderContent() {
    const options = this.props.options || []
    const value = this.state.value
    return (
      <div className="pl-3 pr-3 pb-1">
        <h5 className="mt-0 mb-2 text-bold">{$L('选择去向')}</h5>
        {this.props.message && <div className="text-muted mb-2">{this.props.message}</div>}
        <div className="list-group" style={{ maxHeight: 260, overflowY: 'auto' }}>
          {options.map((o) => (
            <label key={o.value} className={`list-group-item list-group-item-action d-flex align-items-center py-2 px-3 mb-0${value === o.value ? ' active' : ''}`}>
              <input type="radio" className="mr-2" name="rbPickOption" checked={value === o.value} onChange={() => this.setState({ value: o.value })} />
              <span>{o.label}</span>
            </label>
          ))}
        </div>
        <div className="mt-3">
          <button type="button" className="btn btn-secondary btn-space" onClick={() => this.hide()}>
            {$L('取消')}
          </button>
          <button type="button" className="btn btn-primary btn-space" disabled={!value} onClick={() => this._confirm()}>
            {$L('确认去向')}
          </button>
        </div>
      </div>
    )
  }

  _confirm() {
    if (!this.state.value) return
    const cb = this.props.onConfirm
    const close = () => this.hide()
    if (typeof cb === 'function') cb(this.state.value, close)
    else close()
  }
}

const AFX_STATES = { 1: $L('运行中'), 2: $L('等待处理'), 3: $L('已完成'), 4: $L('失败'), 5: $L('已终止'), 6: $L('等待分支完成') }
const AFX_WAITS = { 1: $L('等待条件'), 2: $L('待人工复核'), 3: $L('待确认'), 4: $L('待选择去向'), 5: $L('等待分支完成') }
const AFX_PSTATES = { 1: $L('执行中'), 2: $L('成功'), 3: $L('失败'), 4: $L('跳过'), 5: $L('等待条件'), 6: $L('待确认'), 7: $L('待选择去向'), 8: $L('等待分支完成') }
const AFX_PSTATE_CLAZZ = { 1: 'primary', 2: 'success', 3: 'danger', 4: 'secondary', 5: 'warning', 6: 'warning', 7: 'warning', 8: 'warning' }
const AFX_STATE_CLAZZ = { 1: 'primary', 2: 'warning', 3: 'success', 4: 'danger', 5: 'secondary', 6: 'warning' }
// 步骤状态映射到系统 approved-steps 的圆点态：10 通过、11 失败、21 等待、1 未进行
const AFX_STEP_STATE = { 1: 21, 2: 10, 3: 11, 4: 1, 5: 21, 6: 21, 7: 21, 8: 21 }

const afxFieldOf = (fields, name) => {
  const raw = String(name || '').replace(/^&/, '')
  return (fields || []).find((f) => f.name === raw) || null
}

const afxConditionValue = (item, field) => {
  if (!item || OP_NOVALUE.indexOf(item.op) > -1) return ''
  const value = item.value
  if (value === undefined || value === null || value === '') return ''
  if (field && field.type === 'BOOL') {
    const boolVal = String(value)
    if (boolVal === 'T' || boolVal === 'true' || boolVal === '1') return $L('是')
    if (boolVal === 'F' || boolVal === 'false' || boolVal === '0') return $L('否')
  }
  const value2 = item.value2
  if (value2 !== undefined && value2 !== null && value2 !== '') return `${value} ~ ${value2}`
  return String(value)
}

const afxConditionText = (fields, item) => {
  const field = afxFieldOf(fields, item.field)
  const label = field ? field.label || field.name : String(item.field || '').replace(/^&/, '')
  const op = OP_TYPE[item.op] || item.op || ''
  const value = afxConditionValue(item, field)
  return `${label} ${op}${value ? ' ' + value : ''}`.trim()
}

const afxGateUnmetText = (fieldsByEntity, gate) => {
  const fields = fieldsByEntity[(gate.filter && gate.filter.entity) || '']
  return (gate.unmet || []).map((u) => afxConditionText(fields, u)).join('，')
}

const afxRouteTarget = (rd) => {
  if (rd.humanPick) return rd.humanPickName || rd.humanPick
  return rd.nextName || rd.next || '-'
}

// 置信度配色：80% 及以上绿，60% 及以上黄，其余红
const afxConfidenceCls = (pct) => (pct >= 80 ? 'text-success' : pct >= 60 ? 'text-warning' : 'text-danger')
const AFX_MD_MAX = 150

// AI 编排：流程任务节点轨迹弹窗（管理端监控与任务中心共用，只读模式隐藏操作区）
class AfxTraceDlg extends RbAlert {
  state = { ...this.props, inst: this.props.instance, fields: {}, mdOpen: {}, mdOver: {}, reviewSel: {} }
  _mdEls = {}

  componentDidMount() {
    super.componentDidMount()
    this.loadTrace()
  }

  loadTrace() {
    const url = this.props.traceUrl || '/admin/aibot2/aiflow/trace'
    const params = this.props.traceParams || { id: this.state.inst.id }
    $.get(url, params, (res) => {
      if (res && res.error_code) {
        RbHighbar.error(res.error_msg || $L('加载失败'))
        return
      }
      const data = res && res.data
      const trace = Array.isArray(data) ? data : (data && data.trace) || []
      const inst = !Array.isArray(data) && data && data.instance ? data.instance : this.state.inst
      this.setState({ trace, inst }, () => {
        this._loadGateFields(trace)
        setTimeout(() => this._measureMd(), 0)
      })
    })
  }

  _measureMd() {
    const mdOver = { ...this.state.mdOver }
    let changed = false
    Object.keys(this._mdEls).forEach((id) => {
      const isOver = this._mdEls[id].scrollHeight > AFX_MD_MAX
      if (!!mdOver[id] !== isOver) {
        mdOver[id] = isOver
        changed = true
      }
    })
    if (changed) this.setState({ mdOver })
  }

  _loadGateFields(trace) {
    const entities = []
    trace.forEach((s) => {
      const gate = s.gateSnapshot
      const entity = gate && gate.filter && gate.filter.entity
      if (entity && entities.indexOf(entity) === -1 && !this.state.fields[entity]) entities.push(entity)
    })
    entities.forEach((entity) => {
      $.get(`/commons/metadata/fields?entity=${entity}`, (res) => {
        this.setState((st) => ({ fields: { ...st.fields, [entity]: (res && res.data) || [] } }))
      })
    })
  }

  refreshInst() {
    $.get('/admin/aibot2/aiflow/instance-list', { id: this.state.inst.id }, (res) => {
      const arr = (res && res.data) || []
      if (arr.length) this.setState({ inst: arr[0] })
    })
  }

  renderContent() {
    const it = this.state.inst
    const trace = this.state.trace || []
    const ops = this.props.readonly ? null : this._ops(it)
    const lastMd = trace.reduce((acc, s, i) => (s.execContent && s.execContent.answer ? i : acc), -1)
    return (
      <div className="pl-3 pr-3">
        <div className="mb-3">
          <h5 className="mt-0 mb-2" title={`${it.flowName} · ${it.mainRecordLabel}`}>
            {it.flowName}
            {it.mainRecordLabel ? <span className="badge badge-light ml-1">{it.mainRecordLabel}</span> : null}
          </h5>
          <div className="d-flex flex-wrap align-items-center text-muted fs-12">
            <span className={`badge badge-pill badge-${AFX_STATE_CLAZZ[it.state] || 'secondary'}`}>{AFX_STATES[it.state]}</span>
            {it.waitKind && AFX_WAITS[it.waitKind] && AFX_WAITS[it.waitKind] !== AFX_STATES[it.state] && <span className="badge badge-pill badge-warning ml-1">{AFX_WAITS[it.waitKind]}</span>}
            <span className="ml-2">
              {$L('开始时间')} <DateShow date={it.startedOn} />
            </span>
            {it.currentNodeName && (
              <span className="ml-2">
                {$L('当前节点')} {it.currentNodeName}
              </span>
            )}
          </div>

          {(it.stateContent || ops) && (
            <div className="border rounded bg-light p-2 mt-3">
              {it.stateContent && <div>{it.stateContent}</div>}
              {ops && <div className={it.stateContent ? 'mt-2' : ''}>{ops}</div>}
            </div>
          )}
        </div>

        <ul className="timeline approved-steps afx-trace mt-3 mr-0">
          {trace.map((s, i) => this._renderStep(s, i, lastMd))}
          {trace.length === 0 && <li className="text-center text-muted fs-12 py-4">{$L('暂无执行记录')}</li>}
        </ul>
      </div>
    )
  }

  _renderStep(s, index, lastMd) {
    const rd = s.routeDecision
    const gate = s.gateSnapshot
    const exec = s.execContent || {}
    const hasMd = !!exec.answer
    const mdOver = this.state.mdOver[s.id]
    const mdOpen = this.state.mdOpen[s.id] !== undefined ? this.state.mdOpen[s.id] : index === lastMd
    const pct = rd && rd.confidence !== null && rd.confidence !== undefined ? Math.max(0, Math.min(100, Math.round(rd.confidence * 100))) : null
    const infoCls = 'border rounded bg-light p-2 mt-2 fs-12'
    const humanPick = rd && rd.humanPick
    const rejected = s.state === 4 && !!s.confirmUser
    const pstateLabel = rejected ? $L('已驳回') : humanPick ? $L('已选路') : s.state === 2 && s.confirmUser ? $L('已确认') : AFX_PSTATES[s.state]
    const pstateClazz = rejected ? 'danger' : humanPick ? 'primary' : AFX_PSTATE_CLAZZ[s.state] || 'secondary'
    return (
      <li key={s.id} className={`timeline-item state${AFX_STEP_STATE[s.state] || 21} afx-nt-${s.nodeType || 'BIZ'}`}>
        <div className="timeline-content">
          <div className="d-flex flex-wrap align-items-center">
            <span className="font-weight-bold">{s.nodeName}</span>
            <span className={`badge badge-pill badge-${pstateClazz} ml-1`}>{pstateLabel}</span>
            <span className="ml-auto text-muted fs-12">
              <DateShow date={s.startedOn} />
              {(s.operatorLabel || s.operator) && (
                <span className="ml-2">
                  {$L('操作人')} {s.operatorLabel || s.operator}
                </span>
              )}
              {s.confirmUser && (
                <span className="ml-2">
                  · {$L('确认人')} {s.confirmUserLabel || s.confirmUser}
                </span>
              )}
            </span>
          </div>
          {s.recordLabel && (
            <div className="fs-12 text-muted mt-1">
              {$L('业务记录')} {s.recordLabel}
            </div>
          )}
          {rd && (
            <div className={infoCls}>
              <div className="d-flex flex-wrap align-items-center">
                <span className="text-muted">{$L('去向')}</span>
                <span className="font-weight-bold ml-2">{afxRouteTarget(rd)}</span>
                {pct !== null && (
                  <span className="ml-auto text-muted">
                    {$L('置信度')}
                    <span className={`font-weight-bold ml-1 ${afxConfidenceCls(pct)}`}>{pct}%</span>
                  </span>
                )}
              </div>
              {rd.reason && <div className="border-top mt-2 pt-2 text-muted">{rd.reason}</div>}
            </div>
          )}
          {gate && gate.unmet && gate.unmet.length > 0 && (
            <div className={infoCls}>
              <span className="text-muted">{$L('未满足条件')}</span> {afxGateUnmetText(this.state.fields, gate)}
            </div>
          )}
          {gate && gate.progress && (
            <div className={infoCls}>
              <span className="text-muted">{$L('分支进度')}</span> {gate.progress}
            </div>
          )}
          {exec.error && <div className="alert alert-danger py-1 px-2 mt-2 mb-0 fs-12">{exec.error}</div>}
          {hasMd && (
            <div className="mt-2">
              <div
                ref={(el) => {
                  if (el) this._mdEls[s.id] = el
                  else delete this._mdEls[s.id]
                }}
                className="markdown-body afx-trace-md border rounded bg-light p-3 fs-12"
                style={mdOver && !mdOpen ? { maxHeight: AFX_MD_MAX, overflow: 'hidden' } : undefined}>
                <Md2Html markdown={exec.answer} />
              </div>
              {mdOver && (
                <button className="btn btn-link btn-sm w-auto p-0" type="button" onClick={() => this.setState({ mdOpen: { ...this.state.mdOpen, [s.id]: !mdOpen } })}>
                  {mdOpen ? $L('收起') : $L('展开全文')}
                </button>
              )}
            </div>
          )}
          {exec.reviews && exec.reviews.length > 0 && this._renderReviews(s, exec.reviews)}
        </div>
      </li>
    )
  }

  _renderReviews(s, reviews) {
    const cfg = s.reviewConfig
    const minConf = cfg ? cfg.minConfidence : null
    const isPassed = (r) => minConf !== null && (r.confidence || 0) >= minConf
    const anyPassed = minConf !== null && reviews.some(isPassed)
    const selIdx = this.state.reviewSel[s.id] !== undefined && this.state.reviewSel[s.id] < reviews.length ? this.state.reviewSel[s.id] : reviews.length - 1
    const sel = reviews[selIdx]
    const selPct = Math.round((sel.confidence || 0) * 100)
    return (
      <div className="border rounded bg-light p-2 mt-2 fs-12 afx-rv">
        <div className="d-flex flex-wrap align-items-center">
          <span className="font-weight-bold">{$L('复核')}</span>
          {minConf !== null && <span className={`badge badge-pill ml-1 badge-${anyPassed ? 'success' : 'warning'}`}>{anyPassed ? $L('复核通过') : $L('未达阈值')}</span>}
          {cfg && (
            <span className="text-muted ml-2">
              {$L('通过阈值')} {Math.round(minConf * 100)}% · {$L('最多 %s 轮', cfg.rounds)}
            </span>
          )}
        </div>
        <ul className="nav nav-tabs nav-tabs-segment afx-rv-tabs">
          {reviews.map((r, i) => {
            const pct = Math.round((r.confidence || 0) * 100)
            return (
              <li className="nav-item" key={r.round}>
                <a className={`nav-link ${i === selIdx ? 'active' : ''}`} onClick={() => this.setState({ reviewSel: { ...this.state.reviewSel, [s.id]: i } })}>
                  {$L('第 %s 轮', r.round)} <span className={`font-weight-bold ${afxConfidenceCls(pct)}`}>{pct}%</span>
                </a>
              </li>
            )
          })}
        </ul>
        <div className="border-top mt-2 pt-2 afx-rv-detail">
          <div className="text-muted">
            {$L('第 %s 轮', sel.round)} <span className={`font-weight-bold ml-1 ${afxConfidenceCls(selPct)}`}>{selPct}%</span>
            {minConf !== null && <span className="ml-2">{isPassed(sel) ? $L('达到阈值') : $L('未达阈值')}</span>}
          </div>
          {sel.reason && <div className="afx-rv-reason">{sel.reason}</div>}
        </div>
      </div>
    )
  }

  _ops(it) {
    const btn = (key, label, cls, onClick, disabled) => (
      <button key={key} className={`btn btn-sm ${cls || 'btn-light'} mr-1`} disabled={disabled} onClick={onClick}>
        {label}
      </button>
    )
    const terminate = () => btn('terminate', $L('终止'), 'btn-light', () => this._op('terminate'))
    if (it.state === 4)
      return (
        <div>
          {btn('retry', $L('重试'), 'btn-primary', () => this._op('retry'))}
          {terminate()}
        </div>
      )
    if (it.state === 1 || it.waitKind === 1 || it.waitKind === 5) return <div>{terminate()}</div>
    if (it.state === 3 || it.state === 5) return <div className="text-muted fs-12">{$L('无可用操作')}</div>
    if (it.waitKind === 2 || it.waitKind === 3) {
      const isReview = it.waitKind === 2
      return (
        <div>
          {btn('confirm', isReview ? $L('认可执行') : $L('确认执行'), 'btn-primary', () => this._confirm(it))}
          {btn('reject', isReview ? $L('驳回重做') : $L('驳回'), 'btn-light', () => this._reject(it))}
          {isReview && terminate()}
        </div>
      )
    }
    if (it.waitKind === 4) {
      const candidates = it.candidates || []
      return (
        <div>
          {btn('pick-route', $L('选择去向'), 'btn-primary', () => this._pickRoute(it), !candidates.length)}
          {terminate()}
        </div>
      )
    }
    return null
  }

  _confirmDo(message, type, confirmText, onConfirm) {
    RbAlert.create(message, {
      type: type,
      confirmText: confirmText,
      confirm: function () {
        this.hide()
        onConfirm()
      },
    })
  }

  _confirm(it) {
    const isReview = it.waitKind === 2
    this._confirmDo(isReview ? $L('认可执行该节点？') : $L('确认执行该节点？'), 'primary', isReview ? $L('认可执行') : $L('确认执行'), () => this._op('confirm', {}))
  }

  _reject(it) {
    renderRbcomp(
      <AiflowRejectDlg
        waitKind={it.waitKind}
        onDone={(comment, close) => {
          close()
          this._op('reject', { comment: comment })
        }}
      />,
    )
  }

  _pickRoute(it) {
    renderRbcomp(
      <AiflowPickRouteDlg
        message={it.stateContent}
        options={(it.candidates || []).map((c) => ({ value: c.id, label: c.name }))}
        onConfirm={(value, close) => {
          close()
          this._op('pick-route', { target: value })
        }}
      />,
    )
  }

  _op(op, extra) {
    const run = () => {
      $.post(`/admin/aibot2/aiflow/${op}`, JSON.stringify({ id: this.state.inst.id, ...(extra || {}) }), (res) => {
        if (res.error_code === 0) {
          RbHighbar.success($L('操作已提交'))
          this.refreshInst()
          this.loadTrace()
          typeof this.props.onOp === 'function' && this.props.onOp()
        } else {
          RbHighbar.error(res.error_msg)
        }
      })
    }
    if (op === 'terminate') {
      this._confirmDo($L('确认终止该流程任务？未完成的子任务将一并终止，已保存的业务记录会保留'), 'danger', $L('终止'), run)
    } else {
      run()
    }
  }
}
