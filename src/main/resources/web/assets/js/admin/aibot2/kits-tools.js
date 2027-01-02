/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* global ShowEnable */

// 工具分组与隐藏项（与智能体选择器共用，定义见 tool-meta.js）
const { TOOL_GROUPS, TOOL_HIDES, toolGroupOf, toolOrderOf } = window

$(document).ready(() => {
  ToolList.load()

  const $kw = $('#toolKeyword')
  const $clear = $('#toolClear')

  const syncClear = () => $clear.toggleClass('hide', !_toolState.keyword && !($kw.val() || '').trim())
  const applyKeyword = () => {
    _toolState.keyword = ($kw.val() || '').trim()
    syncClear()
    _renderToolList()
  }

  // 仅切换清除按钮，不实时过滤
  $kw.on('input', syncClear)
  $kw.on('keydown', (e) => {
    if (e.key === 'Enter') applyKeyword()
  })
  $('#toolSearch').on('click', applyKeyword)
  $clear.on('click', () => {
    $kw.val('')
    _toolState.keyword = ''
    syncClear()
    _renderToolList()
    $kw[0].focus()
  })

  $('.J_addCustomTool').on('click', (e) => {
    $stopEvent(e, true)
    if (rb.commercial < 1) {
      RbAlertFree43.create($L('免费版不支持自定义工具 [(查看详情)](https://getrebuild.com/docs/rbv-features)'))
      return
    }
    _editCustomTool()
  })
})

// ~~ Tools

const _toolsData = []
const _toolState = { keyword: '' }

const _renderToolList = function () {
  renderRbcomp(<ToolList data={_toolsData} keyword={_toolState.keyword} />, 'toolsList')
}

class ToolList extends React.Component {
  constructor(props) {
    super(props)
    this.state = { collapsed: {} }
  }

  static load() {
    const $body = $('#toolsList').closest('.aibot-tools-body')
    $.get('/admin/integration/aibot/tool-list', (res) => {
      const data = res.data || []
      _toolsData.length = 0
      data.forEach((item) => _toolsData.push(item))
      $body.children('.list-nodata').toggleClass('hide', _toolsData.length > 0)
      _renderToolList()
    }).always(() => {
      $body.children('.spinner').addClass('hide')
    })
  }

  render() {
    const kw = (this.props.keyword || '').toLowerCase()
    const data = (this.props.data || [])
      .filter((item) => !TOOL_HIDES.includes(item.name))
      .filter((item) => {
        if (!kw) return true
        const desc = item.userDescription || item.description || ''
        return [item.name, desc].some((v) => v && String(v).toLowerCase().includes(kw))
      })

    if (kw && data.length === 0) {
      return (
        <tr>
          <td colSpan="3" className="text-center text-muted py-4">
            {$L('暂无匹配的工具')}
          </td>
        </tr>
      )
    }

    const grouped = {}
    data.forEach((item) => {
      const key = toolGroupOf(item.name, item)
      if (!grouped[key]) grouped[key] = []
      grouped[key].push(item)
    })

    const rows = []
    TOOL_GROUPS.forEach((group) => {
      const items = (grouped[group.key] || []).sort((a, b) => toolOrderOf(a.name, group.key) - toolOrderOf(b.name, group.key))
      if (!items.length) return

      // 分组样式与知识库分类保持一致
      const open = !!kw || !this.state.collapsed[group.key]
      rows.push(
        <tr key={`group-${group.key}`} className={`group-title${kw ? ' searching' : ''}`} onClick={() => this._toggleGroup(group.key)}>
          <td colSpan="3">
            <span className={`kb-group-title${open ? '' : ' collapsed'}`}>
              <i className="zmdi zmdi-chevron-down" />
              <span className="kb-group-name">{$L(group.title)}</span>
              <span className="kb-group-count">({items.length})</span>
            </span>
          </td>
        </tr>,
      )
      if (open) items.forEach((item) => rows.push(this._renderTool(item)))
    })

    return rows
  }

  _toggleGroup(key) {
    if (this.props.keyword) return
    const collapsed = { ...this.state.collapsed }
    collapsed[key] = !collapsed[key]
    this.setState({ collapsed: collapsed })
  }

  _renderTool(item) {
    const desc = (item.userDescription || item.description || '').trim()
    const commercialTool = item.commercial === true
    const customTool = item.custom === true

    if (customTool) {
      return (
        <tr key={item.name}>
          <td>
            <div className="kit-cell">
              <span className="kit-tile">
                <i className="mdi mdi-wrench-outline fs-18" />
              </span>
              <div className="kit-text">
                <div className="kit-name" title={$L('点击复制')} onClick={() => $clipboard(item.name, false)}>
                  {item.name}
                </div>
                <div className="kit-sub text-muted" title={desc || null}>
                  {desc || $L('暂无描述')}
                </div>
              </div>
            </div>
          </td>
          <td>
            <div className="custom-tool-attrs">
              {item.needConfirm && <span className="badge badge-light text-uppercase">{$L('需批准')}</span>}
              {item.adminOnly && <span className="badge badge-light text-uppercase">{$L('管理员')}</span>}
              {!item.adminOnly && !item.anonymous && <span className="badge badge-light text-uppercase">{$L('不可匿名')}</span>}
              {commercialTool && <span className="badge badge-info text-uppercase">{$L('商业工具')}</span>}
              {!item.needConfirm && !item.adminOnly && item.anonymous && !commercialTool && <NoValue />}
            </div>
          </td>
          <td className="actions kit-actions">
            {ShowEnable(item.disabled, item.configId, (checked, e) => {
              this._confirmToggle(checked, e, () => {
                const data = { isDisabled: !checked, metadata: { id: item.configId } }
                $.post('/app/entity/common-save', JSON.stringify(data), (res) => {
                  if (res.error_code === 0) item.disabled = !checked
                  else RbHighbar.error(res.error_msg)
                })
              })
            })}
            <a title={$L('编辑')} className="icon" onClick={() => _editCustomTool(item)}>
              <i className="zmdi zmdi-edit" />
            </a>
            <a title={$L('删除')} className="icon danger-hover" onClick={() => _deleteCustomTool(item)}>
              <i className="zmdi zmdi-delete" />
            </a>
          </td>
        </tr>
      )
    }

    const _saveFn = (checked, e) => {
      if (rb.commercial < 1) {
        if (e && e.target) e.target.checked = !checked
        RbAlertFree43.create()
        return
      }

      this._confirmToggle(checked, e, () => this._saveToolDisabled(item.name, checked))
    }

    return (
      <tr key={item.name}>
        <td>
          <div className="kit-cell">
            <span className="kit-tile">
              <i className="mdi mdi-wrench-outline fs-18" />
            </span>
            <div className="kit-text">
              <div className="kit-name" title={$L('点击复制')} onClick={() => $clipboard(item.name, false)}>
                {item.name}
              </div>
              <div className="kit-sub text-muted" title={desc || null}>
                {desc}
              </div>
            </div>
          </div>
        </td>
        <td>
          {item.needConfirm && <span className="badge badge-light text-uppercase">{$L('需批准')}</span>}
          {item.adminOnly && <span className="badge badge-light text-uppercase">{$L('管理员')}</span>}
          {!item.adminOnly && !item.anonymous && <span className="badge badge-light text-uppercase">{$L('不可匿名')}</span>}
          {commercialTool && <span className="badge badge-info text-uppercase">{$L('商业工具')}</span>}
          {!item.needConfirm && !commercialTool && !item.adminOnly && item.anonymous && <NoValue />}
        </td>
        <td className="actions kit-actions">
          {ShowEnable(item.disabled, item.name, _saveFn)}
          <a title={$L('编辑')} className="icon bosskey-show" onClick={() => _editToolAttrs(item)}>
            <i className="zmdi zmdi-edit" />
          </a>
        </td>
      </tr>
    )
  }

  _confirmToggle(checked, e, doSave) {
    if (checked) {
      doSave()
      return
    }
    const input = e ? e.target : null
    let confirmed = false
    RbAlert.create($L('关闭后 Rex AI 将失去此能力。确定关闭吗？'), {
      onConfirm: function () {
        confirmed = true
        this.hide()
        doSave()
      },
      onHide: () => {
        if (!confirmed && input) input.checked = true
      },
    })
  }

  _saveToolDisabled(name, checked) {
    const item = _toolsData.find((x) => x.name === name)
    $.post('/admin/integration/aibot/tool-attrs', JSON.stringify({ tool: name, disabled: !checked }), (res) => {
      if (res.error_code === 0) {
        if (item) item.disabled = !checked
      } else {
        RbHighbar.error(res.error_msg)
        _renderToolList()
      }
    })
  }
}

const _editToolAttrs = function (item) {
  renderRbcomp(<DlgToolAttrs item={item} />)
}

class DlgToolAttrs extends RbModalHandler {
  constructor(props) {
    super(props)
    const item = props.item || {}
    this.state = {
      noAnonymous: item.anonymous !== true,
      needConfirm: item.needConfirm === true,
    }
  }

  render() {
    const item = this.props.item || {}
    const adminOnly = item.adminOnly === true
    const anonymousDisabled = adminOnly || item.anonymousCapable !== true
    const { noAnonymous, needConfirm } = this.state

    return (
      <RbModal ref={(c) => (this._dlg = c)} title={$L('编辑%s', $L('工具属性'))} disposeOnHide>
        <div className="form tool-attrs-form">
          <div className="form-group row pb-0">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('工具类型')}</label>
            <div className="col-sm-7">
              <div className="form-control-plaintext text-bold">{item.name}</div>
            </div>
          </div>
          {this._renderCheck('noAnonymous', $L('不可匿名'), noAnonymous, anonymousDisabled, $L('公开访问为匿名会话，勾选后该工具不可用'))}
          {this._renderCheck('needConfirm', $L('需批准'), needConfirm, item.confirmable !== true, $L('先生成改动清单，用户确认后才执行'))}

          <div className="form-group row footer">
            <div className="col-sm-7 offset-sm-3" ref={(c) => (this._$btn = c)}>
              <button className="btn btn-primary" type="button" onClick={() => this._onSave()}>
                {$L('确定')}
              </button>
              <button className="btn btn-link" type="button" onClick={() => this.hide()}>
                {$L('取消')}
              </button>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  _renderCheck(name, label, checked, disabled, desc) {
    return (
      <div className="form-group row" key={name}>
        <div className="col-sm-7 offset-sm-3">
          <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mb-0">
            <input
              type="checkbox"
              className="custom-control-input"
              id={`tool-attr-${name}`}
              checked={checked}
              disabled={disabled === true}
              onChange={(e) => this.setState({ [name]: e.target.checked })}
            />
            <span className="custom-control-label">{label}</span>
          </label>
          {desc && <p className="form-text mb-0">{desc}</p>}
        </div>
      </div>
    )
  }

  _onSave() {
    const item = this.props.item || {}
    const anonymousDisabled = item.adminOnly === true || item.anonymousCapable !== true
    const anonymous = anonymousDisabled ? false : !this.state.noAnonymous
    const data = {
      tool: item.name,
      anonymous: anonymous,
      needConfirm: this.state.needConfirm,
    }
    const $btn = $(this._$btn).find('.btn-primary').button('loading')
    $.post('/admin/integration/aibot/tool-attrs', JSON.stringify(data), (res) => {
      if (res.error_code === 0) {
        const target = _toolsData.find((x) => x.name === item.name) || item
        Object.assign(target, {
          anonymous: anonymous,
          needConfirm: this.state.needConfirm,
        })
        this.hide()
        _renderToolList()
      } else {
        RbHighbar.error(res.error_msg)
        $btn.button('reset')
      }
    })
  }
}

const _editCustomTool = function (item) {
  renderRbcomp(<DlgCustomToolEdit item={item} />)
}

const _deleteCustomTool = function (item) {
  RbAlert.create($L('确认删除此工具？'), {
    type: 'danger',
    confirmText: $L('删除'),
    confirm: function () {
      this.disabled(true)
      $.post(`/app/entity/common-delete?id=${item.configId}`, (res) => {
        if (res.error_code === 0) {
          this.hide()
          ToolList.load()
        } else {
          RbHighbar.error(res.error_msg)
          this.disabled()
        }
      })
    },
  })
}

class DlgCustomToolEdit extends RbModalHandler {
  constructor(props) {
    super(props)
    const item = props.item || {}
    const conf = item.config || {}
    const isEdit = !!item.configId
    this.state = {
      types: [],
      toolType: item.toolType || '',
      suffix: conf.suffix || '',
      template: '',
      noAnonymous: isEdit ? conf.anonymous !== true : true,
      needConfirm: isEdit ? item.needConfirm === true : true,
    }
    this._$fields = {}
  }

  render() {
    const item = this.props.item || {}
    const conf = item.config || {}
    const { types, toolType } = this.state
    const typeDef = types.find((t) => t.type === toolType)
    const fields = (typeDef && typeDef.configFields) || []
    const isEdit = !!item.configId

    return (
      <RbModal ref={(c) => (this._dlg = c)} title={isEdit ? $L('编辑%s', $L('自定义工具')) : $L('添加%s', $L('自定义工具'))} disposeOnHide>
        <div className="form custom-tool-form">
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('工具类型')}</label>
            <div className="col-sm-7">
              {isEdit ? (
                <input className="form-control form-control-sm" type="text" readOnly value={item.toolTypeTitle || item.toolType || ''} />
              ) : (
                <select className="form-control form-control-sm" value={toolType} onChange={(e) => this.setState({ toolType: e.target.value, template: '' })}>
                  <option value="">{$L('请选择')}</option>
                  {types.map((t) => (
                    <option key={t.type} value={t.type}>
                      {t.title}
                    </option>
                  ))}
                </select>
              )}
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('名称')}</label>
            <div className="col-sm-7">
              <div className="input-group input-group-sm">
                {toolType && (
                  <div className="input-group-prepend">
                    <span className="input-group-text">{toolType + '_'}</span>
                  </div>
                )}
                <input className="form-control form-control-sm" type="text" maxLength="40" readOnly={isEdit} value={this.state.suffix} onChange={(e) => this.setState({ suffix: e.target.value })} />
              </div>
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('说明')}</label>
            <div className="col-sm-7">
              <textarea className="form-control form-control-sm" rows="2" maxLength="200" style={{ resize: 'none' }} defaultValue={conf.description || ''} ref={(c) => (this._$desc = c)} />
              <p className="form-text">{$L('请描述这个工具能做什么')}</p>
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right" />
            <div className="col-sm-7">
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mt-0">
                <input
                  type="checkbox"
                  className="custom-control-input"
                  id="custom-tool-attr-noAnonymous"
                  checked={this.state.noAnonymous === true}
                  onChange={(e) => this.setState({ noAnonymous: e.target.checked })}
                />
                <span className="custom-control-label">{$L('不可匿名')}</span>
              </label>
              <label className="custom-control custom-control-sm custom-checkbox custom-control-inline mt-0">
                <input
                  type="checkbox"
                  className="custom-control-input"
                  id="custom-tool-attr-needConfirm"
                  checked={this.state.needConfirm === true}
                  onChange={(e) => this.setState({ needConfirm: e.target.checked })}
                />
                <span className="custom-control-label">{$L('需批准')}</span>
              </label>
            </div>
          </div>

          {typeDef && typeDef.templates && typeDef.templates.length > 0 && (
            <div className="form-group row">
              <label className="col-sm-3 col-form-label text-sm-right">{$L('模板')}</label>
              <div className="col-sm-7">
                <select className="form-control form-control-sm" value={this.state.template} onChange={(e) => this._applyTemplate(e.target.value, typeDef.templates)}>
                  <option value="">{$L('请选择')}</option>
                  {typeDef.templates.map((tpl) => (
                    <option key={tpl.key} value={tpl.key}>
                      {tpl.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>
          )}
          {fields.map((f) => this._renderField(f, conf, isEdit))}
          <div className="form-group row footer">
            <div className="col-sm-7 offset-sm-3" ref={(c) => (this._$btn = c)}>
              {typeDef && typeDef.testable && (
                <button className="btn btn-secondary mr-2 J_test" type="button" onClick={() => this._onTest()}>
                  {$L('测试连接')}
                </button>
              )}
              <button className="btn btn-primary" type="button" onClick={() => this._onSave()}>
                {$L('确定')}
              </button>
              <button className="btn btn-link" type="button" onClick={() => this.hide()}>
                {$L('取消')}
              </button>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()
    $.get('/admin/integration/aibot/custom-tool-types', (res) => {
      if (res.error_code === 0) {
        const types = res.data || []
        let toolType = this.state.toolType
        if (!toolType && types.length === 1) toolType = types[0].type
        this.setState({ types: types, toolType: toolType })
      } else {
        RbHighbar.error(res.error_msg)
      }
    })
  }

  _renderField(f, conf, isEdit) {
    const label = f.label || f.name
    const raw = conf[f.name]
    const value = raw !== undefined && raw !== null ? String(raw) : f.default || ''
    const required = f.required === true

    if (f.type === 'radio') {
      const options = f.options || []
      return (
        <div className="form-group row" key={f.name}>
          <label className="col-sm-3 col-form-label text-sm-right">
            {label}
            {required && <span className="text-danger">*</span>}
          </label>
          <div className="col-sm-7">
            <div ref={(c) => (this._$fields[f.name] = c)}>
              {options.map((opt) => (
                <label key={opt.value} className="custom-control custom-radio custom-control-sm custom-control-inline mb-1" style={{ marginTop: 8 }}>
                  <input type="radio" className="custom-control-input" name={`custom-${f.name}`} value={opt.value} defaultChecked={value === opt.value} />
                  <span className="custom-control-label">{opt.label}</span>
                </label>
              ))}
            </div>
          </div>
        </div>
      )
    }

    if (f.type === 'select') {
      const options = f.options || []
      return (
        <div className="form-group row" key={f.name}>
          <label className="col-sm-3 col-form-label text-sm-right">
            {label}
            {required && <span className="text-danger">*</span>}
          </label>
          <div className="col-sm-7">
            <select className="form-control form-control-sm" defaultValue={value} ref={(c) => (this._$fields[f.name] = c)}>
              {options.map((opt) => (
                <option key={opt.value} value={opt.value}>
                  {opt.label}
                </option>
              ))}
            </select>
          </div>
        </div>
      )
    }

    if (f.type === 'textarea') {
      return (
        <div className="form-group row" key={f.name}>
          <label className="col-sm-3 col-form-label text-sm-right">
            {label}
            {required && <span className="text-danger">*</span>}
          </label>
          <div className="col-sm-7">
            <textarea className="form-control form-control-sm" rows={4} placeholder={f.placeholder || ''} defaultValue={value} ref={(c) => (this._$fields[f.name] = c)} />
          </div>
        </div>
      )
    }

    const secret = f.secret === true || f.type === 'password'
    return (
      <div className="form-group row" key={f.name}>
        <label className="col-sm-3 col-form-label text-sm-right">
          {label}
          {required && <span className="text-danger">*</span>}
        </label>
        <div className="col-sm-7">
          <input
            className="form-control form-control-sm"
            type={secret ? 'password' : 'text'}
            autoComplete={secret ? 'new-password' : 'off'}
            placeholder={secret ? (isEdit ? $L('留空保持不变') : '') : f.placeholder || ''}
            defaultValue={secret ? '' : value}
            ref={(c) => (this._$fields[f.name] = c)}
          />
        </div>
      </div>
    )
  }

  _applyTemplate(key, templates) {
    this.setState({ template: key })
    if (!key) return

    const tpl = (templates || []).find((t) => t.key === key)
    if (!tpl) return

    const values = tpl.values || {}
    Object.keys(values).forEach((name) => {
      const $el = $(this._$fields[name])
      if (!$el.length) return
      const raw = values[name]
      const value = raw === null || raw === undefined ? '' : String(raw)
      if ($el.is('select')) {
        $el.val(value)
      } else if ($el.find('input[type="radio"]').length) {
        $el.find(`input[type="radio"][value="${value}"]`).prop('checked', true)
      } else {
        $el.val(value)
      }
    })
  }

  _collectConfig() {
    const item = this.props.item || {}
    const toolType = item.toolType || this.state.toolType
    if (!toolType) {
      RbHighbar.create($L('请选择%s', $L('工具类型')))
      return null
    }

    const typeDef = (this.state.types || []).find((t) => t.type === toolType)
    const fields = (typeDef && typeDef.configFields) || []
    const config = {
      toolType: toolType,
      suffix: $trim(this.state.suffix || ''),
      description: $trim($(this._$desc).val()),
    }
    for (let i = 0; i < fields.length; i++) {
      const f = fields[i]
      let value
      if (f.type === 'radio') value = $(this._$fields[f.name]).find('input:checked').val()
      else value = $(this._$fields[f.name]).val()
      value = typeof value === 'string' ? value.trim() : value

      const secret = f.secret === true || f.type === 'password'
      if (f.required && !value && !(secret && item.configId)) {
        RbHighbar.create($L('请填写%s', f.label || f.name))
        return null
      }
      if (!value) continue
      config[f.name] = value
    }
    config.anonymous = this.state.noAnonymous !== true
    config.needConfirm = this.state.needConfirm === true
    return config
  }

  _onTest() {
    const item = this.props.item || {}
    const config = this._collectConfig()
    if (!config) return

    const data = {
      toolType: config.toolType,
      config: JSON.stringify(config),
      configId: item.configId || null,
    }

    const $btn = $(this._$btn).find('.J_test').button('loading')
    $.post('/admin/integration/aibot/custom-tool-test', JSON.stringify(data), (res) => {
      $btn.button('reset')
      if (res.error_code === 0) {
        RbHighbar.success($L('连接成功'))
      } else {
        RbHighbar.error(res.error_msg)
      }
    })
  }

  _onSave() {
    const item = this.props.item || {}
    const toolType = item.toolType || this.state.toolType
    if (!toolType) {
      RbHighbar.create($L('请选择%s', $L('工具类型')))
      return
    }

    const suffix = $trim(this.state.suffix || '')
    const config = this._collectConfig()
    if (!config) return

    const data = {
      name: suffix,
      type: 'CUSTOM_TOOL',
      config: JSON.stringify(config),
      metadata: { entity: 'AibotConfig', id: item.configId || null },
    }

    const $btn = $(this._$btn).find('.btn-primary').button('loading')
    $.post('/app/entity/common-save', JSON.stringify(data), (res) => {
      if (res.error_code === 0) {
        this.hide()
        ToolList.load()
      } else {
        RbHighbar.error(res.error_msg)
        $btn.button('reset')
      }
    })
  }
}
