/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* global autosize, ShowEnable */

$(document).ready(() => {
  if ($('#skillsList').length) SkillList.load()
  if ($('#kbList').length) KbList.load()
  if ($('#toolsList').length) ToolList.load()

  if ($('#kbKeyword').length) {
    const $kw = $('#kbKeyword')
    const $clear = $('#kbClear')

    const syncClear = () => $clear.toggleClass('hide', !_kbState.keyword && !($kw.val() || '').trim())
    const applyKeyword = () => {
      _kbState.keyword = ($kw.val() || '').trim()
      syncClear()
      _kbRenderList()
    }

    // 仅切换清除按钮，不实时过滤
    $kw.on('input', syncClear)
    $kw.on('keydown', (e) => {
      if (e.key === 'Enter') applyKeyword()
    })
    $('#kbSearch').on('click', applyKeyword)
    $clear.on('click', () => {
      $kw.val('')
      _kbState.keyword = ''
      syncClear()
      _kbRenderList()
      $kw[0].focus()
    })
  }

  $('.J_addSkill').on('click', (e) => {
    $stopEvent(e, true)
    _editSkill()
  })
  $('.J_addCustomTool').on('click', (e) => {
    $stopEvent(e, true)
    _editCustomTool()
  })
  $('.J_addKb').on('click', (e) => {
    $stopEvent(e, true)
    renderRbcomp(<DlgKbEdit title={$L('添加知识库')} categories={_kbCategories} />)
  })

  $('.J_batchUploadKb').on('click', (e) => {
    $stopEvent(e, true)

    const $file = $('<input type="file" multiple data-maxsize="52428800" data-updir="AIBOT_KBS" />').appendTo('body').hide()

    $multipleUploader($file[0], (res) => {
      const data = {
        name: res.file.name.replace(/\.[^.]+$/, ''),
        type: 'KNOWLEDGE',
        config: JSON.stringify({
          sourceType: 'FILE',
          sourceConfig: JSON.stringify({ file: res.key }),
          wikiStatus: 'NONE',
          pageCount: 0,
        }),
        metadata: { entity: 'AibotConfig', id: null },
      }
      $.post('/app/entity/common-save', JSON.stringify(data), (saveRes) => {
        if (saveRes.error_code === 0) {
          $.post(`/admin/integration/aibot/kb-build?id=${saveRes.data.id}`)
          $setTimeout(() => KbList.load(), 2000, 'KbList.load')
        } else {
          RbHighbar.error(saveRes.error_msg)
        }
      })
    })

    setTimeout(() => $file.click(), 20)
  })

  $('.J_rebuildKb').on('click', (e) => {
    $stopEvent(e, true)
    RbAlert.create($L('确认重建全部知识库索引？'), {
      confirmText: $L('重建'),
      confirm: function () {
        this.hide()
        $.get('/admin/integration/aibot/kb-list', (res) => {
          const data = res.data || []
          data.forEach((item) => {
            $.post(`/admin/integration/aibot/kb-build?id=${item.id}`)
          })

          $setTimeout(() => KbList.load(), 3000, 'KbList.load')
        })
      },
    })
  })
})

// ~~ Knowledge

// 列表图标（与侧栏导航一致）
const KitIconBook = () => (
  <span className="kit-tile">
    <i className="mdi mdi-book-search-outline fs-18" />
  </span>
)

const KitIconSkill = () => (
  <span className="kit-tile">
    <i className="mdi mdi-flash-outline fs-18" />
  </span>
)

const KitIconTool = () => (
  <span className="kit-tile">
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round">
      <path d="M14.5 6.5a4 4 0 0 0-5.4 5.4L3 18l3 3 6.1-6.1a4 4 0 0 0 5.4-5.4l-2.4 2.4-2.6-2.6z" />
    </svg>
  </span>
)

// ~~ 知识库分类/搜索

const _kbAllData = []
const _kbCategories = []
// keyword: 搜索关键字；collapsed: groupKey -> true 表示收起
const _kbState = { keyword: '', collapsed: {} }

const _kbCatOf = (item) => (item.category || '').trim()
const _kbGroupKey = (cat) => (cat === '' ? '$NONE$' : `C$${cat}`)
const _kbCatLabel = (cat) => cat || $L('未分类')

const _kbCollectCategories = function () {
  _kbCategories.length = 0
  const seen = {}
  _kbAllData.forEach((item) => {
    const cat = _kbCatOf(item)
    if (!cat || seen[cat]) return
    seen[cat] = true
    _kbCategories.push(cat)
  })
  _kbCategories.sort((a, b) => a.localeCompare(b, 'zh-CN'))
}

const _kbRenderList = function () {
  renderRbcomp(<KbList data={_kbAllData} keyword={_kbState.keyword} />, 'kbList')
}

class KbList extends React.Component {
  static load() {
    const $body = $('#kbList').closest('.aibot-kb-body')
    $.get('/admin/integration/aibot/kb-list', (res) => {
      const data = res.data || []
      _kbAllData.length = 0
      data.forEach((item) => _kbAllData.push(item))
      _kbCollectCategories()

      $body.children('.list-nodata').toggleClass('hide', data.length > 0)
      _kbRenderList()

      // 有索引中的知识库时自动刷新
      if (data.some((item) => item.wikiStatus === 'BUILDING')) {
        $setTimeout(() => KbList.load(), 5000, 'KbList.load')
      }
    }).always(() => {
      $body.children('.spinner').addClass('hide')
    })
  }

  render() {
    const { data, keyword } = this.props
    if (data.length === 0) return []

    const kw = (keyword || '').toLowerCase()
    const items = data.filter((item) => {
      if (!kw) return true
      return [item.name, item.description, _kbCatOf(item)].some((v) => v && String(v).toLowerCase().includes(kw))
    })

    if (items.length === 0) {
      return (
        <tr>
          <td colSpan="4" className="text-center text-muted py-4">
            {$L('暂无匹配的知识库')}
          </td>
        </tr>
      )
    }

    const groups = {}
    items.forEach((item) => {
      const cat = _kbCatOf(item)
      if (!groups[cat]) groups[cat] = []
      groups[cat].push(item)
    })

    const groupCats = _kbCategories.filter((cat) => groups[cat])
    if (groups['']) groupCats.push('')

    return groupCats.map((cat) => {
      const list = groups[cat]
      const open = !!kw || !_kbState.collapsed[_kbGroupKey(cat)]
      return (
        <RF key={`g-${_kbGroupKey(cat)}`}>
          <tr className={`group-title${kw ? ' searching' : ''}`} onClick={() => this._toggleGroup(cat, kw)}>
            <td colSpan="4">
              <span className={`kb-group-title${open ? '' : ' collapsed'}`}>
                <i className="zmdi zmdi-chevron-down" />
                <span className="kb-group-name" title={_kbCatLabel(cat)}>
                  {_kbCatLabel(cat)}
                </span>
                <span className="kb-group-count">({list.length})</span>
              </span>
            </td>
          </tr>
          {open && list.map((item) => this._renderRow(item))}
        </RF>
      )
    })
  }

  _toggleGroup(cat, keyword) {
    if (keyword) return
    const key = _kbGroupKey(cat)
    _kbState.collapsed[key] = !_kbState.collapsed[key]
    _kbRenderList()
  }

  _renderRow(item) {
    let pages
    if (item.wikiStatus === 'BUILDING') {
      pages = <span className="badge badge-warning">{$L('索引中')}</span>
    } else if (item.wikiStatus === 'FAILED') {
      pages = <span className="badge badge-danger">{$L('索引失败')}</span>
    } else if (item.wikiStatus === 'READY') {
      pages =
        item.pageCount > 0 ? (
          <a href={`${rb.baseUrl}${location.pathname.indexOf('/admin/integration/aibot-kb') !== -1 ? '/admin/integration/aibot-kb' : '/admin/aibot2/kb'}/${item.id}/content`} title={$L('查看内容')}>
            {item.pageCount}
          </a>
        ) : (
          0
        )
    } else {
      pages = <span className="badge badge-secondary">{$L('未索引')}</span>
    }

    let source = <NoValue />
    if (item.sourceType === 'FILE') source = $L('文件')
    else if (item.sourceType === 'TEXT') source = $L('文本')

    return (
      <tr key={item.id}>
        <td>
          <div className="kit-cell">
            <KitIconBook />
            <div className="kit-text">
              <div className="kit-name">{item.name}</div>
              <div className="kit-sub text-muted" title={item.description || null}>
                {item.description || $L('暂无描述')}
              </div>
            </div>
          </div>
        </td>
        <td className="text-muted">{source}</td>
        <td>
          {pages}
          {item.indexedOn && (
            <div className="kit-sub text-muted" title={$L('索引时间')}>
              <DateShow date={item.indexedOn} />
            </div>
          )}
        </td>
        <td className="actions kit-actions">
          {ShowEnable(item.isDisabled, item.id)}
          <a title={$L('编辑')} className="icon" onClick={() => _editKb(item)}>
            <i className="zmdi zmdi-edit" />
          </a>
          <a title={$L('删除')} className="icon danger-hover" onClick={() => _deleteKb(item)}>
            <i className="zmdi zmdi-delete" />
          </a>
        </td>
      </tr>
    )
  }
}

// 获取知识库源文件
const _getKbFile = function (item) {
  try {
    return (JSON.parse(item.sourceConfig || '{}') || {}).file || ''
  } catch (e) {
    return ''
  }
}

const _editKb = function (item) {
  renderRbcomp(<DlgKbEdit item={item} categories={_kbCategories} title={item ? $L('编辑知识库') : $L('添加知识库')} />)
}

const _deleteKb = function (item) {
  RbAlert.create($L('确认删除此知识库？'), {
    type: 'danger',
    confirmText: $L('删除'),
    confirm: function () {
      this.disabled(true)
      $.post(`/app/entity/common-delete?id=${item.id}`, (res) => {
        if (res.error_code === 0) {
          this.hide()
          KbList.load()
        } else {
          RbHighbar.error(res.error_msg)
          this.disabled()
        }
      })
    },
  })
}

class DlgKbEdit extends RbModalHandler {
  constructor(props) {
    super(props)
    this.state = { ...props, fileKey: null, fileName: null }
    this._catListId = $random('kbCatList-', true, 8)
  }

  render() {
    const item = this.props.item || {}
    const isFile = item.sourceType === 'FILE'
    return (
      <RbModal ref={(c) => (this._dlg = c)} title={this.props.title} disposeOnHide>
        <div>
          <form>
            <div className="form-group row">
              <label className="col-sm-3 col-form-label text-sm-right">{$L('知识库名称')}</label>
              <div className="col-sm-7">
                <input className="form-control form-control-sm" type="text" maxLength="200" ref={(c) => (this._$name = c)} defaultValue={item.name || ''} autoFocus />
              </div>
            </div>
            <div className="form-group row">
              <label className="col-sm-3 col-form-label text-sm-right">{$L('描述')}</label>
              <div className="col-sm-7">
                <input className="form-control form-control-sm" type="text" maxLength="500" ref={(c) => (this._$desc = c)} defaultValue={item.description || ''} placeholder={$L('选填')} />
              </div>
            </div>
            <div className="form-group row">
              <label className="col-sm-3 col-form-label text-sm-right">{$L('分类')}</label>
              <div className="col-sm-7">
                <input
                  className="form-control form-control-sm"
                  type="text"
                  maxLength="100"
                  list={this._catListId}
                  ref={(c) => (this._$category = c)}
                  defaultValue={_kbCatOf(item)}
                  placeholder={$L('选填')}
                />
                <datalist id={this._catListId}>
                  {(this.props.categories || []).map((c) => (
                    <option value={c} key={c} />
                  ))}
                </datalist>
              </div>
            </div>
            <div className="form-group row">
              <label className="col-sm-3 col-form-label text-sm-right">{$L('内容')}</label>
              <div className="col-sm-7">
                <div className="mb-1 file-select">
                  <input type="file" className="inputfile" id="DlgKbEdit__file" data-maxsize="52428800" data-updir="AIBOT_KBS" ref={(c) => (this._$file = c)} />
                  <label htmlFor="DlgKbEdit__file" className="btn-secondary">
                    <span className="zmdi zmdi-upload" />
                    <span className="ml-1">{$L('上传文件')}</span>
                  </label>
                  {this.state.fileName ? <b className="text-underline ml-2">{this.state.fileName}</b> : null}
                  {!this.state.fileName && isFile && _getKbFile(item) && (
                    <a className="ml-2 text-bold text-dark text-underline" title={$L('下载文件')} href={`${rb.baseUrl}/filex/download/${_getKbFile(item)}`} target="_blank">
                      {$fileCutName(_getKbFile(item))}
                    </a>
                  )}
                </div>
                <textarea
                  className="form-control form-control-sm"
                  ref={(c) => (this._$text = c)}
                  defaultValue={!isFile ? this._getSourceConfig('text', item.sourceConfig) : ''}
                  placeholder={$L('输入内容，或上传文件自动解析')}
                />
              </div>
            </div>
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
          </form>
        </div>
      </RbModal>
    )
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()

    $multipleUploader(this._$file, (res) => {
      this.setState({ fileKey: res.key, fileName: res.file.name })
      if (!$(this._$name).val()) $(this._$name).val(res.file.name.replace(/\.[^.]+$/, ''))
    })

    setTimeout(() => autosize(this._$text), 100)
  }

  _getSourceConfig(key, sourceConfig) {
    if (!sourceConfig) return ''
    try {
      const cfg = JSON.parse(sourceConfig)
      return cfg[key] || ''
    } catch (e) {
      return ''
    }
  }

  _onSave() {
    const name = $(this._$name).val()
    if (!name) {
      RbHighbar.create($L('请输入名称'))
      return
    }

    const item = this.props.item || {}
    const text = $(this._$text).val()
    const fileKey = this.state.fileKey
    const category = ($(this._$category).val() || '').trim()

    let sourceType,
      sourceConfig,
      needBuild = false
    if (fileKey) {
      sourceType = 'FILE'
      sourceConfig = JSON.stringify({ file: fileKey })
      needBuild = true
    } else if (text) {
      sourceType = 'TEXT'
      sourceConfig = JSON.stringify({ text: text })
      // 仅当文本内容变化时才需要重新构建
      const oldText = item.id ? this._getSourceConfig('text', item.sourceConfig) : null
      needBuild = text !== oldText
    } else if (item.id && item.sourceConfig) {
      // 仅修改名称/描述/分类，沿用原内容
      sourceType = item.sourceType
      sourceConfig = item.sourceConfig
      needBuild = false
    } else {
      RbHighbar.create($L('请输入内容或上传文件'))
      return
    }

    const itemId = item.id || null
    const config = {
      description: $(this._$desc).val(),
      sourceType: sourceType,
      sourceConfig: sourceConfig,
      wikiStatus: needBuild ? 'NONE' : item.wikiStatus || 'NONE',
      pageCount: needBuild ? 0 : item.pageCount || 0,
    }
    if (category) config.category = category
    if (!needBuild && item.indexedOn) config.indexedOn = item.indexedOn
    const data = {
      name: name,
      type: 'KNOWLEDGE',
      config: JSON.stringify(config),
      metadata: {
        entity: 'AibotConfig',
        id: itemId,
      },
    }

    const $btn = $(this._$btn).find('.btn').button('loading')
    $.post('/app/entity/common-save', JSON.stringify(data), (res) => {
      if (res.error_code === 0) {
        const newId = itemId || res.data.id
        const next = () => {
          $btn.button('reset')
          this.hide()
          KbList.load()
        }

        // 内容未变化无需重新构建
        if (needBuild) {
          $.post(`/admin/integration/aibot/kb-build?id=${newId}`, next)
        } else {
          next()
        }
      } else {
        RbHighbar.error(res.error_msg)
        $btn.button('reset')
      }
    })
  }
}

// ~~ Skills

class SkillList extends React.Component {
  static load() {
    const $body = $('#skillsList').closest('.aibot-skills-body')
    $.get('/admin/integration/aibot/skill-list', (res) => {
      const data = res.data || []
      $body.children('.list-nodata').toggleClass('hide', data.length > 0)
      renderRbcomp(<SkillList data={data} />, 'skillsList')
    }).always(() => {
      $body.children('.spinner').addClass('hide')
    })
  }

  render() {
    return (this.props.data || []).map((item) => this._renderRow(item))
  }

  _renderRow(item) {
    const cfg = item.config || {}
    return (
      <tr key={item.id}>
        <td>
          <div className="kit-cell">
            <KitIconSkill />
            <div className="kit-text">
              <div className="kit-name">
                {item.name}
                {isAdminSkill(cfg.description) && <span className="badge badge-warning ml-1">{$L('限管理员')}</span>}
              </div>
              <div className="kit-sub text-muted" title={cfg.description || null}>
                {cfg.description || $L('暂无描述')}
              </div>
            </div>
          </div>
        </td>
        <td className="text-muted">
          {cfg.prompt ? (
            <span className="kit-prompt" title={cfg.prompt}>
              {cfg.prompt}
            </span>
          ) : (
            <NoValue />
          )}
        </td>
        <td className="actions kit-actions">
          {ShowEnable(item.isDisabled, item.id)}
          <a title={$L('编辑')} className="icon" onClick={() => _editSkill(item)}>
            <i className="zmdi zmdi-edit" />
          </a>
          <a title={$L('删除')} className="icon danger-hover" onClick={() => _deleteSkill(item)}>
            <i className="zmdi zmdi-delete" />
          </a>
        </td>
      </tr>
    )
  }
}

const _editSkill = function (item) {
  renderRbcomp(<DlgSkillEdit item={item} title={item ? $L('编辑技能') : $L('添加技能')} />)
}

const _deleteSkill = function (item) {
  RbAlert.create($L('确认删除此技能？'), {
    type: 'danger',
    confirmText: $L('删除'),
    confirm: function () {
      this.disabled(true)
      $.post(`/app/entity/common-delete?id=${item.id}`, (res) => {
        if (res.error_code === 0) {
          this.hide()
          SkillList.load()
        } else {
          RbHighbar.error(res.error_msg)
          this.disabled()
        }
      })
    },
  })
}

class DlgSkillEdit extends RbModalHandler {
  constructor(props) {
    super(props)
    this.state = { ...props }
    this._$refs = {}
  }

  render() {
    const conf = (this.props.item || {}).config || {}

    // 修改
    if (this.props.item) {
      return (
        <RbModal ref={(c) => (this._dlg = c)} title={this.props.title} disposeOnHide>
          {this._renderFormContent(conf)}
        </RbModal>
      )
    }

    const skills = this.state.skills || []
    return (
      <RbModal
        ref={(c) => (this._dlg = c)}
        title={
          <RF>
            {this.props.title}
            <AiCreateButton presetContent={$L('帮我做一个技能。先向我确认技能用途和使用场景，确认后再创建。')} />
          </RF>
        }
        disposeOnHide>
        <div className="tab-container" style={{ marginTop: -10 }} ref={(c) => (this._$container = c)}>
          <ul className="nav nav-tabs">
            <li className="nav-item">
              <a className="nav-link active" href="#SKILL_MANUAL" data-toggle="tab">
                {$L('手动')}
              </a>
            </li>
            <li className="nav-item">
              <a className="nav-link" href="#SKILL_IMPORT" data-toggle="tab">
                {$L('从 RB 仓库导入')}
              </a>
            </li>
          </ul>
          <div className="tab-content m-0 pb-0">
            <div className="tab-pane active" id="SKILL_MANUAL">
              {this._renderFormContent(conf)}
            </div>
            <div className="tab-pane" id="SKILL_IMPORT">
              <div className="init-models" ref={(c) => (this._$skills = c)}>
                <fieldset>
                  <legend>
                    <div className="row">
                      <div className="col">
                        <strong>{$L('共 %d 个可用技能', skills.length)}</strong>
                      </div>
                      <div className="col text-right">
                        <label className="custom-control custom-checkbox custom-control-inline custom-control-sm" title={$L('全选')}>
                          <input className="custom-control-input" type="checkbox" onClick={(e) => this._handleSelectAll(e)} />
                          <span className="custom-control-label" />
                        </label>
                      </div>
                    </div>
                  </legend>
                  <form>
                    {skills.map((item, idx) => {
                      return (
                        <div key={idx}>
                          <label className="custom-control custom-checkbox m-0" title={item.description} ref={(c) => (this._$refs[item.name] = c)}>
                            <input className="custom-control-input" type="checkbox" value={item.name} />
                            <span className="custom-control-label text-bold">{item.name}</span>
                            <p>{item.description}</p>
                          </label>
                        </div>
                      )
                    })}
                  </form>
                </fieldset>
              </div>
              <div className="dialog-footer">
                <div className="float-right">
                  <button type="button" className="btn btn-primary" ref={(c) => (this._$importBtn = c)} onClick={() => this._onImport()}>
                    {$L('开始导入')}
                  </button>
                </div>
                <div className="float-right">
                  <p className="protips mt-2 pr-2">{$L('可在导入后根据自身需求做适当调整/修改')}</p>
                </div>
                <div className="clearfix" />
              </div>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  // 表单内容（新建/修改共用）
  _renderFormContent(conf) {
    return (
      <div className="form">
        <div className="form-group row">
          <label className="col-sm-3 col-form-label text-sm-right">{$L('技能名称')}</label>
          <div className="col-sm-7">
            <input className="form-control form-control-sm" type="text" maxLength="40" ref={(c) => (this._$name = c)} defaultValue={conf.name || ''} autoFocus />
          </div>
        </div>
        <div className="form-group row">
          <label className="col-sm-3 col-form-label text-sm-right">{$L('描述')}</label>
          <div className="col-sm-7">
            <input className="form-control form-control-sm" type="text" maxLength="100" ref={(c) => (this._$desc = c)} defaultValue={conf.description || ''} />
          </div>
        </div>
        <div className="form-group row">
          <label className="col-sm-3 col-form-label text-sm-right">{$L('提示词')}</label>
          <div className="col-sm-7">
            <textarea className="form-control form-control-sm" ref={(c) => (this._$prompt = c)} defaultValue={conf.prompt || ''} />
          </div>
        </div>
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
    )
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()

    setTimeout(() => autosize(this._$prompt), 100)

    if (!this.props.item) this._loadSkills()
  }

  _loadSkills() {
    $.get('/admin/rbstore/load-index?type=skills', (res) => {
      if (res.error_code === 0) this.setState({ skills: res.data })
      else RbHighbar.error(res.error_msg)
    })
  }

  _handleSelectAll(e) {
    const chk = $(e.currentTarget).prop('checked')
    $(this._$skills)
      .find('form input')
      .each(function () {
        $(this).prop('checked', chk)
      })
  }

  _onImport() {
    const selected = []
    $(this._$skills)
      .find('form input')
      .each(function () {
        const $chk = $(this)
        if ($chk.prop('checked')) selected.push($chk.val())
      })

    if (selected.length === 0) {
      RbHighbar.create($L('请选择要导入的技能'))
      return
    }

    const $btn = $(this._$importBtn).button('loading')
    $.post(`/admin/integration/aibot/import-skills?names=${encodeURIComponent(selected.join(','))}`, (res) => {
      if (res.error_code === 0) {
        this.hide()
        RbHighbar.success($L('成功导入 %d 个技能', selected.length))
        SkillList.load()
      } else {
        RbHighbar.error(res.error_msg)
        $btn.button('reset')
      }
    })
  }

  _onSave() {
    const item = this.props.item || {}
    const name = $(this._$name).val()
    const desc = $(this._$desc).val()
    const prompt = $(this._$prompt).val()
    if (!name || !desc || !prompt) {
      RbHighbar.create($L('请输入技能名称、描述和提示词'))
      return
    }

    const data = {
      name: name,
      type: 'SKILL',
      config: JSON.stringify({
        name: name,
        description: desc,
        prompt: prompt,
      }),
      metadata: {
        entity: 'AibotConfig',
        id: item.id || null,
      },
    }

    const $btn = $(this._$btn).find('.btn').button('loading')
    $.post('/app/entity/common-save', JSON.stringify(data), (res) => {
      if (res.error_code === 0) {
        this.hide()
        SkillList.load()
      } else {
        RbHighbar.error(res.error_msg)
        $btn.button('reset')
      }
    })
  }
}

// ~~ Tools

// 工具/技能分组与隐藏项（与智能体选择器共用，定义见 tool-meta.js）
const { TOOL_GROUPS, TOOL_HIDES, toolGroupOf, toolOrderOf, isAdminSkill } = window

let _toolsData = []
class ToolList extends React.Component {
  constructor(props) {
    super(props)
    this.state = { collapsed: {} }
  }

  static load() {
    const $body = $('#toolsList').closest('.aibot-tools-body')
    $.get('/admin/integration/aibot/tool-list', (res) => {
      _toolsData = res.data || []
      $body.children('.list-nodata').toggleClass('hide', _toolsData.length > 0)
      renderRbcomp(<ToolList data={_toolsData} />, 'toolsList')
    }).always(() => {
      $body.children('.spinner').addClass('hide')
    })
  }

  render() {
    const data = (this.props.data || []).filter((item) => !TOOL_HIDES.includes(item.name)).sort((a, b) => toolOrderOf(a.name) - toolOrderOf(b.name))
    const grouped = {}
    data.forEach((item) => {
      const key = toolGroupOf(item.name, item)
      if (!grouped[key]) grouped[key] = []
      grouped[key].push(item)
    })

    const rows = []
    TOOL_GROUPS.forEach((group) => {
      const items = grouped[group.key] || []
      if (!items.length) return

      // 分组样式与知识库分类保持一致
      const open = !this.state.collapsed[group.key]
      rows.push(
        <tr key={`group-${group.key}`} className="group-title" onClick={() => this._toggleGroup(group.key)}>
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
              <KitIconTool />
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
              {commercialTool && <span className="badge badge-info">{$L('商业工具')}</span>}
              {item.adminOnly && <span className="badge badge-light">{$L('管理员')}</span>}
              {item.onDemand && <span className="badge badge-light">{$L('按需加载')}</span>}
              <span className="custom-tool-actions">
                <a title={$L('编辑')} className="icon" onClick={() => _editCustomTool(item)}>
                  <i className="zmdi zmdi-edit" />
                </a>
                <a title={$L('删除')} className="icon danger-hover" onClick={() => _deleteCustomTool(item)}>
                  <i className="zmdi zmdi-delete" />
                </a>
              </span>
            </div>
          </td>
          <td>
            {ShowEnable(item.disabled, item.configId, (checked) => {
              const data = { isDisabled: !checked, metadata: { id: item.configId } }
              $.post('/app/entity/common-save', JSON.stringify(data), (res) => {
                if (res.error_code === 0) item.disabled = !checked
                else RbHighbar.error(res.error_msg)
              })
            })}
          </td>
        </tr>
      )
    }

    const _saveFn = (checked, e) => {
      if (rb.commercial < 1) {
        RbAlertFree43.create()
        return
      }

      if (checked) {
        this._saveToolsDisabled(item.name, true)
        return
      }

      const input = e ? e.target : null
      const doSave = () => this._saveToolsDisabled(item.name, false)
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

    return (
      <tr key={item.name}>
        <td>
          <div className="kit-cell">
            <KitIconTool />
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
          {item.needConfirm && <span className="badge badge-light">{$L('需批准')}</span>}
          {item.adminOnly && <span className="badge badge-light">{$L('管理员')}</span>}
          {!item.adminOnly && item.noAnonymous && <span className="badge badge-light">{$L('不可匿名')}</span>}
          {commercialTool && <span className="badge badge-info">{$L('商业工具')}</span>}
          {!item.needConfirm && !commercialTool && !item.adminOnly && !item.noAnonymous && <NoValue />}
        </td>
        <td>{ShowEnable(item.disabled, item.name, _saveFn)}</td>
      </tr>
    )
  }

  _saveToolsDisabled(name, checked) {
    const item = _toolsData.find((x) => x.name === name)
    if (item) item.disabled = !checked

    const disabled = _toolsData.filter((x) => !x.custom && x.disabled).map((x) => x.name)
    $.post('/admin/integration/aibot', JSON.stringify({ AibotToolsDisabled: disabled.join(',') }), (res) => {
      if (res.error_code !== 0) RbHighbar.error(res.error_msg)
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
    this.state = { types: [], toolType: item.toolType || '', suffix: conf.suffix || '', template: '' }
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
      <RbModal ref={(c) => (this._dlg = c)} title={isEdit ? $L('编辑自定义工具') : $L('添加自定义工具')} disposeOnHide>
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
            <label className="col-sm-3 col-form-label text-sm-right">
              {$L('名称')}
              <span className="text-danger">*</span>
            </label>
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
              <textarea className="form-control form-control-sm" rows="2" maxLength="200" defaultValue={conf.description || ''} ref={(c) => (this._$desc = c)} />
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
              {typeDef && typeDef.type === 'DatabaseOpTool' && (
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
                <label key={opt.value} className="custom-control custom-radio custom-control-inline">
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
            placeholder={secret && isEdit ? $L('留空保持不变') : ''}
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
      RbHighbar.create($L('请选择工具类型'))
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
      RbHighbar.create($L('请选择工具类型'))
      return
    }

    const suffix = $trim(this.state.suffix || '')
    if (!suffix) {
      RbHighbar.create($L('请输入名称'))
      return
    }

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
