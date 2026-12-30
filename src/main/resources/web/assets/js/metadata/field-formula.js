/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// ~~ 字段匹配配置组件
// eslint-disable-next-line no-unused-vars
class MatchFields extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
    this.state.targetFields = this.reset(props, true)
  }

  // fix:3.8.2
  _groupFields38() {
    let _groupFields = this.state.groupFields
    if (_groupFields && typeof _groupFields === 'string') {
      eval(`_groupFields = ${_groupFields}`)
    }
    return _groupFields
  }

  render() {
    const groupFields = this._groupFields38()
    return (
      <div className="group-fields">
        {groupFields && groupFields.length > 0 && (
          <div className="mb-1">
            {groupFields.map((item) => {
              return (
                <span className="d-inline-block mb-1" key={item.targetField}>
                  <span className="badge badge-primary badge-close m-0 mr-1">
                    <span>{FormulaAggregation.getLabel(item.targetField, this.__targetFields)}</span>
                    <i className="mdi mdi-arrow-left-right ml-1 mr-1" />
                    <span>{FormulaAggregation.getLabel(item.sourceField, this.__sourceFields)}</span>
                    <a className="close" title={$L('移除')} onClick={() => this._delGroupField(item.targetField)}>
                      <i className="mdi mdi-close" />
                    </a>
                  </span>
                </span>
              )
            })}
          </div>
        )}

        <div className="row">
          <div className="col-5">
            <select className="form-control form-control-sm" ref={(c) => (this._$targetField = c)}>
              {(this.state.targetFields || []).map((item) => {
                if (['createdBy', 'createdOn', 'modifiedBy', 'modifiedOn', 'owningUser', 'owningDept'].includes(item.name) || item.type === 'DATETIME') return null
                return (
                  <option key={item.name} value={item.name}>
                    {item.label}
                  </option>
                )
              })}
            </select>
            <p>{$L('目标匹配字段')}</p>
          </div>
          <div className="col-5">
            <i className="zmdi mdi mdi-arrow-left-right" />
            <select className="form-control form-control-sm" ref={(c) => (this._$sourceField = c)}>
              {(this.state.sourceFields || []).map((item) => {
                return (
                  <option key={item.name} value={item.name}>
                    {item.label}
                  </option>
                )
              })}
            </select>
            <p>{$L('源匹配字段')}</p>
          </div>
        </div>
        <div className="mt-1">
          <button type="button" className="btn btn-primary btn-sm btn-outline" onClick={() => this._addGroupField()}>
            + {$L('添加')}
          </button>
        </div>
      </div>
    )
  }

  componentDidMount() {
    $(this._$sourceField)
      .select2({ placeholder: $L('选择源匹配字段') })
      .on('change', () => {})

    $(this._$targetField)
      .select2({ placeholder: $L('选择目标匹配字段') })
      .on('change', (e) => {
        let TF = e.target.value
        if (!TF) return
        TF = this.__targetFields.find((x) => x.name === TF)

        // 仅同类型的字段（DATE/DATETIME 兼容）
        const SF = this.__sourceFields.filter((x) => {
          if (TF.type === 'DATE' && x.type === 'DATETIME') return true
          if (TF.type === 'DATETIME' && x.type === 'DATE') return true
          if (TF.type === x.type) {
            if (x.type === 'REFERENCE') return TF.ref[0] === x.ref[0]
            if (x.type === 'CLASSIFICATION') return TF.classification === x.classification
            return true
          }
          // 文本兼容
          if (['TEXT', 'PHONE'].includes(TF.type) && ['TEXT', 'PHONE'].includes(x.type)) return true
          if (['TEXT', 'EMAIL'].includes(TF.type) && ['TEXT', 'EMAIL'].includes(x.type)) return true
          if (['TEXT', 'SERIES'].includes(TF.type) && ['TEXT', 'SERIES'].includes(x.type)) return true
          return false
        })
        this.setState({ sourceFields: SF })
      })
      .trigger('change')
  }

  _addGroupField() {
    const item = { targetField: $(this._$targetField).val(), sourceField: $(this._$sourceField).val() }
    if (!item.targetField) return RbHighbar.create($L('请选择目标匹配字段'))
    if (!item.sourceField) return RbHighbar.create($L('请选择源匹配字段'))

    const groupFields = this._groupFields38()
    let exists = groupFields.find((x) => item.targetField === x.targetField)
    if (exists) return RbHighbar.create($L('目标匹配字段已添加'))
    exists = groupFields.find((x) => item.sourceField === x.sourceField)
    if (exists) return RbHighbar.create($L('源匹配字段已添加'))

    groupFields.push(item)
    this.setState({ groupFields })
  }

  _delGroupField(TF) {
    const groupFields = this._groupFields38().filter((x) => x.targetField !== TF)
    this.setState({ groupFields })
  }

  reset(props, init) {
    this.__targetFields = props.targetFields || []
    this.__sourceFields = props.sourceFields || []

    // TODO 开放更多匹配字段
    const targetFields = []
    this.__targetFields.forEach((item) => {
      if (['SERIES', 'TEXT', 'PHONE', 'EMAIL', 'DATE', 'DATETIME', 'CLASSIFICATION', 'REFERENCE'].includes(item.type)) targetFields.push(item)
    })

    if (init) {
      return targetFields
    } else {
      this.setState({ targetFields, groupFields: props.groupFields || [] }, () => $(this._$targetField).trigger('change'))
    }
  }

  val() {
    return this._groupFields38() || []
  }
}

// 验证公式有效性
function verifyFormula(formula, entity, onConfirm) {
  const b64 = $base64Encode($base64Encode(formula))
  $.post(`/admin/robot/trigger/verify-formula?b64=2&entity=${entity}`, b64, (res) => {
    if (res.error_code === 0) {
      onConfirm()
    } else {
      RbAlert.create(
        <RF>
          <p>{$L('计算公式可能存在错误，执行时可能失败。是否继续？')}</p>
          {res.error_msg && <pre className="text-danger p-2">{res.error_msg}</pre>}
        </RF>,
        {
          type: 'warning',
          onConfirm: function () {
            this.hide()
            onConfirm()
          },
          onCancel: function () {
            this.hide()
          },
        },
      )
    }
  })
}

// ~ 公式编辑器
const INPUT_KEYS = ['+', 1, 2, 3, '-', 4, 5, 6, '×', 7, 8, 9, '÷', '(', ')', 0, '.', $L('回退'), $L('清空')]
class FormulaCalc extends RbAlert {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  renderContent() {
    return (
      <div className="formula-calc">
        <div className="form-control-plaintext formula mb-2" _title={$L('计算公式')} ref={(c) => (this._$formula = c)} />
        <div className="row unselect">
          <div className="col-6">
            <div className="fields rb-scroller" ref={(c) => (this._$fields = c)}>
              <ul className="list-unstyled mb-0" _title={$L('无可用字段')}>
                {this.props.fields.map((item) => {
                  return (
                    <li key={item.name} className={`flag-${item.type || 'N'}`}>
                      <a onClick={() => this.handleInput(item)} title={item.label}>
                        {item.label}
                      </a>
                    </li>
                  )
                })}
              </ul>
            </div>
          </div>
          <div className="col-6 pl-0">
            <ul className="list-unstyled numbers mb-0">
              {this.renderExtraKeys()}
              {INPUT_KEYS.map((item) => {
                return (
                  <li className="list-inline-item" key={`N-${item}`}>
                    <a onClick={() => this.handleInput(item)}>{item}</a>
                  </li>
                )
              })}
              <li className="list-inline-item">
                <a onClick={() => this.confirm()} className="confirm">
                  {$L('确定')}
                </a>
              </li>
            </ul>
          </div>
        </div>
      </div>
    )
  }

  componentDidMount() {
    super.componentDidMount()
    $(this._$fields).perfectScrollbar()

    if (this.props.initFormula) {
      const split = this.props.initFormula.match(/({[^}]+})|(.)/g)
      split.forEach((v) => {
        if (v.startsWith('{') && v.endsWith('}')) {
          let field = v.substring(1, v.length - 1)
          let fieldName43 = field.split('$$$$')[0]
          let label = `[${field.toUpperCase()}]`
          this.props.fields.forEach((f) => {
            if (f.name === fieldName43) {
              label = f.label
            }
          })
          this.handleInput({ name: field, label: label })
        } else {
          this.handleInput(v)
        }
      })
    }
  }

  renderExtraKeys() {
    return null
  }

  handleInput(v) {
    if (v === $L('回退')) {
      $(this._$formula).find('.v:last').remove()
    } else if (v === $L('清空')) {
      $(this._$formula).empty()
    } else if (typeof v === 'object') {
      $(`<i class="v field" data-v="{${v.name}}">{${v.label}}</i>`).appendTo(this._$formula)
    } else if (['+', '-', '×', '÷', '(', ')'].includes(v)) {
      $(`<i class="v oper" data-v="${v}">${v}</em>`).appendTo(this._$formula)
    } else {
      $(`<i class="v num" data-v="${v}">${v}</i>`).appendTo(this._$formula)
    }
  }

  confirm() {
    const expr = []
    $(this._$formula)
      .find('i')
      .each(function () {
        expr.push($(this).data('v'))
      })

    const formula = expr.join('')
    const that = this
    function _onConfirm() {
      typeof that.props.onConfirm === 'function' && that.props.onConfirm(formula)
      that.hide()
    }

    if (formula && this.props.verifyFormula) {
      verifyFormula(formula, this.props.entity, _onConfirm)
    } else {
      _onConfirm()
    }
  }

  // 公式文本化
  static textFormula(formula, fields) {
    if (!formula) return ''

    for (let i = 0; i < fields.length; i++) {
      const field = fields[i]
      formula = formula.replace(new RegExp(`\\{${field.name}\\}`, 'ig'), `{____${field.label}}`)
    }
    formula = formula.replace(new RegExp('\\{____', 'g'), '{') // fix: Label 与 Name 名称冲突

    return formula //.toUpperCase()
  }
}

// ~~ 日期公式编辑器
// eslint-disable-next-line no-unused-vars
class FormulaDate extends RbAlert {
  constructor(props) {
    super(props)
    this.state = { calcNum: 1, calcUnit: props.type === 'TIME' ? 'H' : 'D' }
  }

  renderContent() {
    const base = this.props.base ? this.props.base : [['NOW', $L('当前时间')]]
    return (
      <form className="ml-6 mr-6">
        <div className="form-group">
          <label className="text-bold">{$L('设置日期公式')}</label>
          <div className="input-group">
            <select className="form-control form-control-sm" ref={(c) => (this._$base = c)}>
              {base.map((item) => {
                return (
                  <option key={item[0]} value={item[0]}>
                    {item[1]}
                  </option>
                )
              })}
            </select>
            <select className="form-control form-control-sm ml-1" onChange={(e) => this.setState({ calcOp: e.target.value })}>
              <option value="">{$L('不计算')}</option>
              <option value="+">{$L('加上')}</option>
              <option value="-">{$L('减去')}</option>
            </select>
            <input
              type="number"
              min="1"
              max="999999"
              className="form-control form-control-sm ml-1"
              defaultValue="1"
              disabled={!this.state.calcOp}
              onChange={(e) => this.setState({ calcNum: e.target.value })}
            />
            <select className="form-control form-control-sm ml-1" disabled={!this.state.calcOp} onChange={(e) => this.setState({ calcUnit: e.target.value })}>
              {this.props.type !== 'TIME' && (
                <RF>
                  <option value="D">{$L('日')}</option>
                  <option value="M">{$L('月')}</option>
                  <option value="Y">{$L('年')}</option>
                </RF>
              )}
              {(this.props.type === 'DATETIME' || this.props.type === 'TIME') && (
                <RF>
                  <option value="H">{$L('小时')}</option>
                  <option value="I">{$L('分钟')}</option>
                </RF>
              )}
            </select>
          </div>
        </div>
        <div className="form-group mb-1">
          <button type="button" className="btn btn-primary" onClick={() => this.confirm()}>
            {$L('确定')}
          </button>
        </div>
      </form>
    )
  }

  confirm() {
    let expr = $(this._$base).val()
    if (!expr) return

    if (this.state.calcOp) {
      if (isNaN(this.state.calcNum) || this.state.calcNum < 1) {
        return RbHighbar.create($L('请输入数字'))
      }
      expr += ` ${this.state.calcOp} ${this.state.calcNum}${this.state.calcUnit}`
    }

    typeof this.props.onConfirm === 'function' && this.props.onConfirm(`{${expr}}`)
    this.hide()
  }
}

// https://getrebuild.com/docs/topic/write-formula
const FUNC_DESCS = {
  AIASK: '向 AI 提问并返回结果\n语法 : AIASK($USERCONTENT, [$FILE, $PROMPT, $AGENT])',
  CHINESEDATE: '将日期转换为中文日期或农历日期\n语法 : CHINESEDATE($DATE, [$TRADITIONAL])',
  CHINESEYUAN: '将数字转换为人民币大写\n语法 : CHINESEYUAN($NUMBER)',
  CONCATARRAY: '连接多个对象为数组\n语法 : CONCATARRAY($OBJ1, $OBJ2, [$OBJ3, $OBJ4, $OBJ5])',
  CONCATID: '连接多个 ID 为 ID 数组\n语法 : CONCATID($ID1, $ID2, [$ID3, $ID4, $ID5])',
  CURRENTBIZUNIT: '获取当前登录用户所在部门\n语法 : CURRENTBIZUNIT()',
  CURRENTDATE: '获取当前日期时间\n语法 : CURRENTDATE()',
  CURRENTUSER: '获取当前登录用户\n语法 : CURRENTUSER()',
  DATEADD: '日期加，返回加上指定数量后的新日期\n语法 : DATEADD($DATE, $NUMBER, [$UNIT])',
  DATEDIFF: '计算两个日期之间的差值\n语法 : DATEDIFF($DATE1, $DATE2, [$UNIT])',
  DATEPICKAT: '获取日期时间中的指定部分\n语法 : DATEPICKAT($DATE, [$UNIT])',
  DATESUB: '日期减，返回减去指定数量后的新日期\n语法 : DATESUB($DATE, $NUMBER, [$UNIT])',
  FVGET: '读取指定记录的字段值\n语法 : FVGET($ID, $FIELD, [$TRYFIELD...])',
  FVSET: '更新指定记录的字段值\n语法 : FVSET($ID, $FIELD, $VALUE, [$COMMONUPDATE])',
  HANLPPINY: '将中文转换为拼音（全拼或首字母）\n语法 : HANLPPINY($STR, [$FIRST_CHAR])',
  ID: '将文本转换为记录 ID\n语法 : ID($TEXT, $ENTITY)',
  IFNULL: '值为空时返回默认值\n语法 : IFNULL($VALUE, $DEFAULT)',
  ISEQUALS: '判断两个值是否相等\n语法 : ISEQUALS($VALUE1, $VALUE2)',
  ISNULL: '判断值是否为空\n语法 : ISNULL($VALUE)',
  LOCATIONDISTANCE: '计算两个位置的直线距离\n语法 : LOCATIONDISTANCE($LOC1, $LOC2)',
  OVERTIME: '计算两个时间点之间的加班时长\n语法 : OVERTIME($STARTTIME, $ENDTIME, [$WORKSTART, $WORKEND])',
  PDFMERGE: '将多个 PDF 文件合并为一个\n语法 : PDFMERGE($FILENAME, $FILE1, [$FILE2, $FILE3, $FILE4, $FILE5])',
  REPORT: '导出报表\n语法 : REPORT($ID, $REPORTID, [$FORCEPDF, $UPLOADPATH])',
  REQUEST: '请求给定 URL 获取结果\n语法 : REQUEST($URL, [$DEFAULT])',
  SQLQUERY: '执行 SQL 查询并返回字段值\n语法 : SQLQUERY($SQL, [$PARAM1...5])',
  TEXT: '将 ID 值转换为文本\n语法 : TEXT($ID, [$DEFAULT])',
  TODATE: '将日期格式文本转换为日期对象\n语法 : TODATE($STR)',
  TOSTR: '将任意对象转换为文本\n语法 : TOSTR($OBJECT)',
  ZIP: '将多个文件打包为压缩包\n语法 : ZIP($FILENAME, $FILE1, [$FILE2, $FILE3, $FILE4, $FILE5])',
}

// ~ 带字段的编辑器
// eslint-disable-next-line no-undef
class EditorWithFieldVars extends CodeEditor {
  constructor(props) {
    super(props)
    this._isCode = props.isCode === true ? true : false
  }

  render() {
    if (this._isCode) return super.render()

    return (
      <div className="code-editor">
        <textarea className="form-control form-control-sm row3x" placeholder={this.props.placeholder} spellCheck="false" ref={(c) => (this._$content = c)} />
        {this.renderActions()}
      </div>
    )
  }

  renderActions() {
    return (
      <div className={`code-editor-actions btm ${this._isCode ? '' : 'light'}`}>
        {this.props.formatter && (
          <a title={$L('格式化')} onClick={() => this.formatCode()}>
            <i className="icon mdi mdi-wrap" />
          </a>
        )}
        <span className="dropdown">
          <a title={$L('插入字段变量')} data-toggle="dropdown">
            <i className="mdi mdi-code-braces down-1" />
          </a>
          <div className="dropdown-menu auto-scroller dropdown-menu-right" style={{ maxHeight: 388 }} ref={(c) => (this._$fieldVars = c)}>
            {this.state.fieldVars &&
              this.state.fieldVars.map((item) => {
                let typeMark = 'T'
                if (['DATE', 'DATETIME', 'TIME'].includes(item.type)) typeMark = 'D'
                else if (['NUMBER', 'DECIMAL'].includes(item.type)) typeMark = 'N'
                return (
                  <a key={item.name} className="dropdown-item" data-name={item.name} data-pinyin={item.quickCode} onClick={() => this.insertAtCursor(`{${item.name}}`)}>
                    <em>{typeMark}</em>
                    {item.label}
                  </a>
                )
              })}
          </div>
        </span>
        {this.state.funcVars && (
          <span className="dropdown">
            <a title={$L('插入函数')} data-toggle="dropdown">
              <i className="mdi mdi-function-variant" />
            </a>
            <div className="dropdown-menu auto-scroller dropdown-menu-right" style={{ maxHeight: 388 }} ref={(c) => (this._$funcVars = c)}>
              {this.state.funcVars.map((item) => {
                return (
                  <a key={item.name} className="dropdown-item" data-name={item.name} title={FUNC_DESCS[item.name]} onClick={() => this.insertAtCursor(`${item.name}()`)}>
                    {item.label}
                  </a>
                )
              })}
            </div>
          </span>
        )}
        {this.props.canFullscreen && (
          <a title={$L('全屏')} onClick={() => this.resize()}>
            <i className="mdi mdi-fullscreen" />
          </a>
        )}
      </div>
    )
  }

  componentDidMount() {
    super.componentDidMount()

    const fieldsDeep = this.props.fieldsDeep === undefined ? 3 : this.props.fieldsDeep
    $.get(`/commons/metadata/fields?entity=${this.props.entity}&deep=${fieldsDeep}`, (res) => {
      this.setState({ fieldVars: res.data || [] }, () => {
        $(this._$fieldVars).perfectScrollbar()
      })
    })

    // v4.2
    if (this.props.showFuncs) {
      const IGNORED_NAMES = ['CACHE', 'LOG', 'RAWSQLQUERY', 'RAWSQLUPDATE', 'USERUPDATE', 'DEPTUPDATE', 'HANLPSIM', 'HANLPSEG', '$L']
      $.get('/admin/robot/trigger/field-writeback-custom-funcs', (res) => {
        let funcVars = []
        res.data.forEach((name) => {
          if (!IGNORED_NAMES.includes(name)) funcVars.push({ name: name, label: name })
        })
        this.setState({ funcVars }, () => {
          $(this._$funcVars).perfectScrollbar()
          $dropdownMenuSearch(this._$funcVars)
        })

        if (window.AviatorCode) {
          window.AviatorCode.setFunctions(res.data)
          const cm = this._CodeMirror
          if (cm && cm.getOption('mode') === window.AviatorCode.MODE) cm.setOption('mode', window.AviatorCode.MODE)
        }
      })
    }

    if (!this._CodeMirror) {
      // eslint-disable-next-line no-undef
      autosize(this._$content)
      this._autosizeTimer = setTimeout(() => {
        if (!this._$content) return
        const evt = new Event('input')
        this._$content.dispatchEvent(evt)
      }, 200)
    }
    // search
    this._searchTimer = setTimeout(() => {
      if (this._$fieldVars) $dropdownMenuSearch(this._$fieldVars)
    }, 200)
  }

  componentWillUnmount() {
    clearTimeout(this._autosizeTimer)
    clearTimeout(this._searchTimer)
    super.componentWillUnmount()
  }

  resize() {}
}

// ~ 公式编辑器
// eslint-disable-next-line no-unused-vars
class FormulaCalcWithCode extends FormulaCalc {
  renderContent() {
    let forceCode = this.props.forceCode || this.state.useCode
    let initCode = this.props.initFormula
    if (!forceCode && initCode && initCode.startsWith('{{{{')) {
      forceCode = true
    }
    if (FormulaEditor.isCode(initCode) && initCode.startsWith('{{{{')) {
      initCode = initCode.substring(4, initCode.length - 4)
    }

    if (forceCode) {
      return (
        <FormulaEditor
          initCode={initCode}
          onConfirm={(s) => {
            this.props.onConfirm(!$trim(s) ? null : `{{{{${s}}}}}`)
            this.hide()
          }}
          verifyFormula
          entity={this.props.entity}
          fieldsDeep={this.props.fieldsDeep}
        />
      )
    } else {
      return super.renderContent()
    }
  }

  renderExtraKeys() {
    return (
      <RF>
        <li className="list-inline-item">
          <a data-toggle="dropdown">{$L('函数')}</a>
          <div className="dropdown-menu">
            <a className="dropdown-item" onClick={() => this.handleInput('DATEADD')} title={FUNC_DESCS.DATEADD}>
              DATEADD
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('DATESUB')} title={FUNC_DESCS.DATESUB}>
              DATESUB
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('DATEDIFF')} title={FUNC_DESCS.DATEDIFF}>
              DATEDIFF
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('OVERTIME')} title={FUNC_DESCS.OVERTIME}>
              OVERTIME
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('DATEPICKAT')} title={FUNC_DESCS.DATEPICKAT}>
              DATEPICKAT
            </a>
            <div className="dropdown-divider" />
            <a className="dropdown-item pointer" target="_blank" href="https://getrebuild.com/docs/admin/trigger/fieldwriteback#%E4%BD%BF%E7%94%A8%E6%97%A5%E6%9C%9F%E5%87%BD%E6%95%B0">
              <i className="zmdi zmdi-help icon" />
              {$L('如何使用函数')}
            </a>
          </div>
        </li>
        <li className="list-inline-item">
          <a data-toggle="dropdown">{$L('单位')}</a>
          <div className="dropdown-menu">
            <a className="dropdown-item" onClick={() => this.handleInput('H')}>
              H ({$L('小时')})
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('D')}>
              D ({$L('日')})
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('M')}>
              M ({$L('月')})
            </a>
            <a className="dropdown-item" onClick={() => this.handleInput('Y')}>
              Y ({$L('年')})
            </a>
          </div>
        </li>
        <li className="list-inline-item">
          <a onClick={() => this.handleInput('"')}>&#34;</a>
        </li>
        <li className="list-inline-item">
          <a onClick={() => this.handleInput(',')}>,</a>
        </li>
      </RF>
    )
  }

  componentDidMount() {
    if (this._$fields) {
      $(this._$fields).css('max-height', 220)

      const $btn = $(`<a class="switch-code-btn" title="${$L('使用高级计算公式')}"><i class="icon mdi mdi-code-tags"></i></a>`)
      $(this._$formula).addClass('switch-code').after($btn)
      $btn.on('click', () => this.setState({ useCode: true }))
    }

    super.componentDidMount()
  }

  handleInput(v) {
    if (['DATEDIFF', 'DATEADD', 'DATESUB', ',', '"'].includes(v)) {
      $(`<i class="v oper">${v}</em>`).appendTo(this._$formula).attr('data-v', v)

      if (['DATEDIFF', 'DATEADD', 'DATESUB'].includes(v)) {
        setTimeout(() => this.handleInput('('), 200)
      }
    } else {
      super.handleInput(v)
    }
  }
}

// 公式代码编辑器
class FormulaEditor extends React.Component {
  render() {
    return (
      <div>
        <EditorWithFieldVars
          showFuncs
          isCode
          entity={this.props.entity}
          fieldsDeep={this.props.fieldsDeep}
          placeholder="## Support AviatorScript"
          cmOptions={{
            mode: 'text/x-aviator',
            lineWrapping: false,
          }}
          formatter={window.$formatAviator}
          value={this.props.initCode}
          ref={(c) => (this._formulaCode = c)}
        />

        <div className="row mt-2">
          <div className="col pt-2">
            <span className="d-inline-block">
              <a href="https://getrebuild.com/docs/admin/trigger/fieldwriteback#%E9%AB%98%E7%BA%A7%E8%AE%A1%E7%AE%97%E5%85%AC%E5%BC%8F" target="_blank" className="link">
                {$L('如何使用高级计算公式')}
              </a>
              <i className="zmdi zmdi-help zicon" />
            </span>
          </div>
          <div className="col text-right">
            <button type="button" className="btn btn-primary" onClick={() => this.handleConfirm()}>
              {$L('确定')}
            </button>
          </div>
        </div>
      </div>
    )
  }

  handleConfirm() {
    const code = this._formulaCode.val()
    const that = this
    function _onConfirm() {
      typeof that.props.onConfirm === 'function' && that.props.onConfirm(code)
    }

    if (code && this.props.verifyFormula) {
      verifyFormula(code, this.props.entity, _onConfirm)
    } else {
      _onConfirm()
    }
  }

  // --

  // 格式化显示
  static textCode(code) {
    if (!code) return null

    code = code.substr(4, code.length - 8) // Remove {{{{ xxx }}}}
    code = code.replace(/( )/gi, '&nbsp;').replace(/</gi, '&lt;').replace(/\n/gi, '<br/>')
    return <code style={{ lineHeight: 1.2 }} dangerouslySetInnerHTML={{ __html: code }} />
  }

  // 是否公式代码
  static isCode = function (formula) {
    return formula && formula.startsWith('{{{{')
  }

  // 格式化
  static formatText = function (formula, fields) {
    if (!formula) return null

    // CODE
    if (FormulaEditor.isCode(formula)) {
      return FormulaEditor.textCode(formula)
    }
    // compatible: DATE
    if (formula.includes('#')) {
      const fs = formula.split('#')
      const field = fields.find((x) => x.name === fs[0])
      return `{${field ? field.label : `[${fs[0].toUpperCase()}]`}}` + (fs[1] || '')
    }
    // NUM,DATE
    else {
      return FormulaCalc.textFormula(formula, fields)
    }
  }
}

// v4.3
// ~ 聚合公式编辑器
// eslint-disable-next-line no-unused-vars
class FormulaAggregation extends FormulaCalcWithCode {
  renderExtraKeys() {
    return null
  }

  componentDidMount() {
    super.componentDidMount()
    // restore
    $(this._$fields).css('max-height', 185)
  }

  handleInput(v) {
    if (typeof v === 'object') {
      const that = this
      const nameAndMode = v.name.split('$$$$')
      const $field = $(`<span class="v field hover"><i data-toggle="dropdown" data-v="{${nameAndMode[0]}}" data-mode="{${nameAndMode[1] || ''}}" data-name="${v.label}">{${v.label}}<i></span>`)
      const $aggrMenu = $('<div class="dropdown-menu dropdown-menu-sm"></div>').appendTo($field)
      $(['', 'SUM', 'AVG', 'MAX', 'MIN']).each(function () {
        const $a = $(`<a class="dropdown-item" data-mode="${this}">${FormulaAggregation.CALC_MODES[this] || $L('无')}</a>`).appendTo($aggrMenu)
        $a.on('click', function () {
          that._changeCalcMode(this)
        })
      })
      $field.appendTo(this._$formula)

      // 回显
      if (nameAndMode[1] || Object.keys(v).length === 2) {
        $aggrMenu.find(`a[data-mode="${nameAndMode[1] || ''}"]`).trigger('click')
      } else {
        $aggrMenu.find('a:eq(1)').trigger('click') // default:SUM
      }
    } else {
      super.handleInput(v)
    }
  }

  _changeCalcMode(el) {
    el = $(el)
    const $field = el.parent().prev()
    const mode = el.data('mode')
    const modeText = mode ? ` (${FormulaAggregation.CALC_MODES[mode]})` : ''
    $field.attr('data-mode', mode || '').text(`{${$field.data('name')}${modeText}}`)
  }

  confirm() {
    const expr = []
    $(this._$formula)
      .find('i')
      .each(function () {
        const $this = $(this)
        const v = $this.data('v')
        if ($this.attr('data-mode')) expr.push(`${v.substr(0, v.length - 1)}$$$$${$this.attr('data-mode')}}`)
        else expr.push(v)
      })

    let formula
    if ($(this._$formulaInput).val()) formula = $(this._$formulaInput).val()
    else formula = expr.join('')

    const that = this
    function _onConfirm() {
      typeof that.props.onConfirm === 'function' && that.props.onConfirm(formula)
      that.hide()
    }

    if (formula && this.props.verifyFormula) {
      verifyFormula(formula, this.props.entity, _onConfirm)
    } else {
      _onConfirm()
    }
  }

  static CALC_MODES = {
    SUM: $L('求和'),
    COUNT: $L('计数'),
    COUNT2: $L('去重计数'),
    AVG: $L('平均值'),
    MAX: $L('最大值'),
    MIN: $L('最小值'),
    FORMULA: $L('计算公式'),
  }

  /**
   * 公式文本化
   *
   * @param {*} formula
   * @param {*} fields
   * @returns
   */
  static textFormula(formula, fields) {
    if (!formula) return ''

    // v4.3 CODE
    if (FormulaEditor.isCode(formula)) {
      return FormulaEditor.textCode(formula)
    }

    for (let i = 0; i < fields.length; i++) {
      const field = fields[i]
      formula = formula.replace(new RegExp(`\\{${field.name}\\}`, 'ig'), `{${field.label}}`)
      formula = formula.replace(new RegExp(`\\{${field.name}\\$`, 'ig'), `{${field.label}$`)
    }

    const keys = Object.keys(FormulaAggregation.CALC_MODES)
    keys.reverse()
    keys.forEach((k) => {
      formula = formula.replace(new RegExp(`\\$\\$\\$\\$${k}`, 'g'), ` (${FormulaAggregation.CALC_MODES[k]})`)
    })
    return formula
  }

  /**
   * @param {*} name
   * @param {*} fields
   * @returns
   */
  static getLabel(name, fields) {
    const x = fields.find((x) => x.name === name)
    return x ? x.label : `[${name.toUpperCase()}]`
  }
}

// 自定义高亮
let __defineCodeMirror = function () {
  // eslint-disable-next-line no-unused-vars
  window.CodeMirror.defineMode('custom-js', function (config, parserConfig) {
    var javascriptMode = window.CodeMirror.getMode(config, 'javascript')
    return {
      startState: function () {
        return javascriptMode.startState ? javascriptMode.startState() : {}
      },
      copyState: function (state) {
        return javascriptMode.copyState ? javascriptMode.copyState(state) : state
      },
      token: function (stream, state) {
        if (stream.match(/^##.*/)) {
          stream.skipToEnd()
          return 'comment'
        }
        return javascriptMode.token(stream, state)
      },
      indent: function (state, textAfter, line) {
        return javascriptMode.indent ? javascriptMode.indent(state, textAfter, line) : 0
      },
      lineComment: '##', // 这会影响自动注释功能
    }
  })

  // 注册 MIME 类型
  window.CodeMirror.defineMIME('text/x-custom-js', 'custom-js')
}

$(document).ready(() => {
  window.CodeMirror && __defineCodeMirror()
})
