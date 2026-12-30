/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

/* global EditorWithFieldVars verifyFormula */

const wpc = window.__PageConfig
const bProps = { sourceEntity: wpc.referenceEntity, targetEntity: wpc.entityName, field: wpc.fieldName }

$(document).ready(() => {
  $('.J_add-rule').on('click', () => renderRbcomp(<DlgRuleEdit {...bProps} />))
  loadRules()
})

const loadRules = () => {
  $.get(`../auto-fillin-list?field=${wpc.fieldName}`, (res) => {
    const $tbody = $('#dataList tbody').empty()

    $(res.data).each(function () {
      const extConfig = this.extConfig || {}
      const $tr = $('<tr></tr>').appendTo($tbody)
      $(`<td><div>${this.targetFieldLabel}</div></td>`).appendTo($tr)
      const $sf = $(`<td><div>${this.sourceFieldLabel}</div></td>`).appendTo($tr)
      if (extConfig.sourceFieldFormula) {
        $sf.find('div').text($L('计算公式'))
      }

      if (!extConfig.whenCreate && !extConfig.whenUpdate) {
        $(`<td class="text-warning">(${$L('未启用')})</div></td>`).appendTo($tr)
      } else {
        const ruleLabels = []
        if (extConfig.whenCreate) ruleLabels.push($L('新建时'))
        if (extConfig.whenUpdate) ruleLabels.push($L('编辑时'))
        if (extConfig.fillinForce) ruleLabels.push($L('强制回填'))
        if (extConfig.readonlyTargetField) ruleLabels.push($L('目标字段只读'))
        if (extConfig.fillinBackend) ruleLabels.push($L('后端回填'))
        $(`<td>${ruleLabels.join(', ')}</div></td>`).appendTo($tr)
      }

      const $btns = $('<td class="actions"><a class="icon"><i class="zmdi zmdi-settings"></i></a><a class="icon danger-hover"><i class="zmdi zmdi-delete"></i></a></td>').appendTo($tr)
      $btns.find('a:eq(0)').on('click', () => {
        renderRbcomp(<DlgRuleEdit {...bProps} {...extConfig} id={this.id} sourceField={this.sourceField} targetField={this.targetField} />)
      })

      const cfgid = this.id
      $btns.find('a:eq(1)').on('click', () => {
        RbAlert.create($L('确认删除此回填规则？'), {
          type: 'danger',
          confirm: function () {
            this.disabled(true)
            $.post(`/app/entity/common-delete?id=${cfgid}`, (res) => {
              if (res.error_code === 0) {
                RbHighbar.success($L('删除成功'))
                this.hide()
                loadRules()
              } else {
                RbHighbar.error(res.error_msg)
                this.disabled()
              }
            })
          },
        })
      })
    })

    $('#dataList').parent().removeClass('rb-loading-active')
    if (res.data.length === 0) $('.list-nodata').removeClass('hide')
    else $('.list-nodata').addClass('hide')
  })
}

// ~ 规则编辑
class DlgRuleEdit extends RbFormHandler {
  constructor(props) {
    super(props)
    if (!props.id) {
      this.state = { ...this.state, whenCreate: true, whenUpdate: true, fillinForce: true }
    } else {
      if (this.props.sourceFieldFormula) this.state.sourceFieldType = 2
    }
  }

  render() {
    const sourceFieldType = this.state.sourceFieldType || 1
    // 兼容旧版普通公式
    const initFormula = (this.props.sourceFieldFormula || '').replace(/×/g, '*').replace(/÷/g, '/').replace(/\{\{NOW\}\}/g, '{NOW}')
    return (
      <RbModal title={$L('回填规则')} ref={(c) => (this._dlg = c)} disposeOnHide>
        <div className="form" ref={(c) => (this._$form = c)}>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('源字段')}</label>
            <div className="col-sm-7">
              <div className="mt-1">
                <label className="custom-control custom-control-sm custom-radio custom-control-inline mb-2">
                  <input
                    className="custom-control-input"
                    name="sourceFieldType"
                    type="radio"
                    onChange={() => {
                      this.setState({ sourceFieldType: 1 }, () => this._renderTargetFields())
                    }}
                    checked={sourceFieldType === 1}
                    ref={(c) => (this._$sourceType1 = c)}
                  />
                  <span className="custom-control-label">{$L('源字段')}</span>
                </label>
                <label className="custom-control custom-control-sm custom-radio custom-control-inline mb-2">
                  <input
                    className="custom-control-input"
                    name="sourceFieldType"
                    type="radio"
                    onChange={() => {
                      this.setState({ sourceFieldType: 2 }, () => this._renderTargetFields())
                    }}
                    checked={sourceFieldType === 2}
                    ref={(c) => (this._$sourceType2 = c)}
                  />
                  <span className="custom-control-label">{$L('计算公式')} (LAB)</span>
                </label>
              </div>
              <div className={sourceFieldType === 1 ? '' : 'hide'}>
                <select className="form-control form-control-sm" ref={(c) => (this._sourceField = c)}>
                  {(this.state.sourceFields || []).map((item) => {
                    return (
                      <option key={item.name} value={item.name}>
                        {item.label}
                      </option>
                    )
                  })}
                </select>
              </div>
              {sourceFieldType === 2 && (
                <EditorWithFieldVars
                  showFuncs
                  isCode
                  entity={this.props.sourceEntity}
                  placeholder="## Support AviatorScript"
                  cmOptions={{
                    mode: 'text/x-aviator',
                    lineWrapping: false,
                  }}
                  formatter={window.$formatAviator}
                  value={initFormula}
                  ref={(c) => (this._$formulaEditor = c)}
                />
              )}
            </div>
          </div>

          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('目标字段')}</label>
            <div className="col-sm-7">
              <select className="form-control form-control-sm" ref={(c) => (this._targetField = c)}>
                {(this.state.targetFields || []).map((item) => {
                  return (
                    <option key={item.name} value={item.name}>
                      {item.label}
                    </option>
                  )
                })}
              </select>
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right pt-1">{$L('何时回填')}</label>
            <div className="col-sm-7">
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mb-0">
                <input className="custom-control-input" type="checkbox" checked={this.state.whenCreate === true} data-id="whenCreate" onChange={this.handleChange} />
                <span className="custom-control-label">{$L('新建时')}</span>
              </label>
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mb-0">
                <input className="custom-control-input" type="checkbox" checked={this.state.whenUpdate === true} data-id="whenUpdate" onChange={this.handleChange} />
                <span className="custom-control-label">{$L('编辑时')}</span>
              </label>
            </div>
          </div>
          <div className="form-group row pt-2">
            <label className="col-sm-3 col-form-label text-sm-right pt-1">{$L('当目标字段非空时')}</label>
            <div className="col-sm-7">
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mb-0">
                <input className="custom-control-input" type="checkbox" checked={this.state.fillinForce === true} data-id="fillinForce" onChange={this.handleChange} />
                <span className="custom-control-label">{$L('强制回填')}</span>
              </label>
            </div>
          </div>
          <div className="form-group row pt-1">
            <label className="col-sm-3 col-form-label text-sm-right pt-1"></label>
            <div className="col-sm-7">
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mb-0">
                <input className="custom-control-input" type="checkbox" checked={this.state.readonlyTargetField === true} data-id="readonlyTargetField" onChange={this.handleChange} />
                <span className="custom-control-label">
                  {$L('自动设置目标字段为只读')}
                  <i className="zmdi zmdi-help zicon down-1" data-toggle="tooltip" title={$L('本选项仅针对表单有效')} />
                </span>
              </label>
            </div>
          </div>
          <div className="form-group row pt-1">
            <label className="col-sm-3 col-form-label text-sm-right pt-1"></label>
            <div className="col-sm-7">
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mb-0">
                <input className="custom-control-input" type="checkbox" checked={this.state.fillinBackend === true} data-id="fillinBackend" onChange={this.handleChange} />
                <span className="custom-control-label">
                  {$L('同时启用后端回填')} <sup className="rbv" />
                </span>
              </label>
            </div>
          </div>
          <div className="form-group row footer">
            <div className="col-sm-7 offset-sm-3" ref={(c) => (this._btns = c)}>
              <button className="btn btn-primary" type="button" onClick={this.save}>
                {$L('确定')}
              </button>
              <a className="btn btn-link" onClick={this.hide}>
                {$L('取消')}
              </a>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  componentDidMount() {
    this.__select2 = []
    // #1
    $.get(`/commons/metadata/fields?entity=${this.props.targetEntity}`, (res) => {
      this.__targetFieldsCache = res.data
      const $s2target = $(this._targetField).select2({
        placeholder: $L('选择字段'),
        allowClear: false,
      })
      this.__select2.push($s2target)

      // #2
      $.get(`/commons/metadata/fields?entity=${this.props.sourceEntity}&deep=3&referer=withID`, (res) => {
        this.__sourceFieldsCache = res.data
        this.setState({ sourceFields: res.data }, () => {
          const $s2source = $(this._sourceField)
            .select2({
              placeholder: $L('选择字段'),
              allowClear: false,
            })
            .on('change', (e) => this._renderTargetFields(e.target.value))
          this.__select2.push($s2source)

          if (this.props.sourceField) {
            $s2source.val(this.props.sourceField).trigger('change')
          } else {
            $s2source.trigger('change')
          }
        })
      })
    })

    $(this._$form).find('[data-toggle="tooltip"]').tooltip()
  }

  _renderTargetFields(s) {
    if (!this.__targetFieldsCache || !this.__sourceFieldsCache) return
    if (s === undefined) s = $(this._sourceField).val()

    let source = this.__sourceFieldsCache.find((x) => s === x.name)
    if (this.state.sourceFieldType === 2) source = null

    // 显示兼容的目标字段
    const targetFields = []
    $(this.__targetFieldsCache).each(function () {
      if (this.creatable && this.name !== wpc.fieldName && this.type !== 'SERIES' && (!source || $fieldIsCompatible(source, this))) {
        targetFields.push(this)
      }
    })

    // 编辑时保留原目标字段（仍兼容时）
    const prevTarget = this._targetField ? $(this._targetField).val() : null
    const keepTarget = [prevTarget, this.props.targetField].find((t) => t && targetFields.some((x) => x.name === t))
    this.setState({ targetFields: targetFields }, () => {
      if (targetFields.length > 0) {
        this.__select2[0].val(keepTarget || targetFields[0].name).trigger('change')
      }
    })
  }

  save = () => {
    const _data = {
      field: this.props.field,
      sourceField: this.state.sourceFieldType === 2 ? null : $(this._sourceField).val(),
      targetField: $(this._targetField).val(),
    }
    if (!_data.targetField) return RbHighbar.create($L('请选择目标字段'))

    const sourceFieldFormula = this.state.sourceFieldType === 2 ? (this._$formulaEditor.val() || '').trim() : null
    if (this.state.sourceFieldType === 2 && !sourceFieldFormula) {
      return RbHighbar.create($L('请设置计算公式'))
    }

    _data.extConfig = {
      whenCreate: this.state.whenCreate,
      whenUpdate: this.state.whenUpdate,
      fillinForce: this.state.fillinForce,
      readonlyTargetField: this.state.readonlyTargetField,
      fillinBackend: this.state.fillinBackend,
      sourceFieldFormula: sourceFieldFormula || null,
    }
    if (this.props.id) _data.id = this.props.id

    if (rb.commercial < 1 && this.state.fillinBackend) {
      return RbAlertFree43.create($L('免费版不支持使用后端回填 [(查看详情)](https://getrebuild.com/docs/rbv-features)'))
    }

    const _doSave = () => {
      this.disabled(true)
      $.post('../auto-fillin-save', JSON.stringify(_data), (res) => {
        if (res.error_code === 0) {
          this.hide()
          loadRules()
        } else {
          RbHighbar.create(res.error_msg)
          this.disabled()
        }
      })
    }

    if (this.state.sourceFieldType === 2) {
      // 目标记录字段变量 {^field} 仅在运行时求值，校验时以占位值替代
      const verifySource = sourceFieldFormula.replace(/\{\^[0-9a-zA-Z._$]{3,}\}/g, '0')
      verifyFormula(verifySource, this.props.sourceEntity, _doSave)
    } else {
      _doSave()
    }
  }
}
