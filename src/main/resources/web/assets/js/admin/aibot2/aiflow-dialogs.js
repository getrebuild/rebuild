/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

/* eslint-disable no-undef */
/* eslint-disable no-unused-vars */

// AI 编排：驳回弹窗文案，按等待类型区分（2=待人工复核，3=待确认）
const aiflowRejectCopy = (waitKind) => {
  return waitKind === 2 ? { title: $L('驳回重做'), message: $L('驳回意见（会发给智能体修改后重做）') } : { title: $L('驳回'), message: $L('驳回原因（驳回后流程任务将终止，已保存的业务记录会保留）') }
}

// AI 编排：驳回填写意见弹窗
class AiflowRejectDlg extends RbAlert {
  state = { comment: '', submitting: false }

  renderContent() {
    const copy = aiflowRejectCopy(this.props.waitKind)
    return (
      <div className="pl-3 pr-3 pb-1">
        <h5 className="mt-0 mb-2 text-bold">{copy.title}</h5>
        <div className="text-muted mb-2">{copy.message}</div>
        <textarea className="form-control form-control-sm" rows="3" autoFocus value={this.state.comment} onChange={(e) => this.setState({ comment: e.target.value })} />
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
        {this.props.title && <h5 className="mt-0 mb-2 text-bold">{this.props.title}</h5>}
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
            {this.props.confirmText || $L('确定')}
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
