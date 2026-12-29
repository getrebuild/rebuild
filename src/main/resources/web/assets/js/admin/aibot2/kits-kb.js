/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* global autosize, ShowEnable */

$(document).ready(() => {
  KbList.load()

  const $kw = $('#kbKeyword')
  const $clear = $('#kbClear')

  const syncClear = () => $clear.toggleClass('hide', !_kbState.keyword && !($kw.val() || '').trim())
  const applyKeyword = () => {
    _kbState.keyword = ($kw.val() || '').trim()
    syncClear()
    _renderKbList()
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
    _renderKbList()
    $kw[0].focus()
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

const _kbData = []
const _kbCategories = []
// keyword: 搜索关键字；collapsed: groupKey -> true 表示收起
const _kbState = { keyword: '', collapsed: {} }

const _kbCatOf = (item) => (item.category || '').trim()
const _kbGroupKey = (cat) => (cat === '' ? '$NONE$' : `C$${cat}`)
const _kbCatLabel = (cat) => cat || $L('未分类')

const _kbCollectCategories = function () {
  _kbCategories.length = 0
  const seen = {}
  _kbData.forEach((item) => {
    const cat = _kbCatOf(item)
    if (!cat || seen[cat]) return
    seen[cat] = true
    _kbCategories.push(cat)
  })
  _kbCategories.sort((a, b) => a.localeCompare(b, 'zh-CN'))
}

const _renderKbList = function () {
  renderRbcomp(<KbList data={_kbData} keyword={_kbState.keyword} />, 'kbList')
}

class KbList extends React.Component {
  static load() {
    const $body = $('#kbList').closest('.aibot-kb-body')
    $.get('/admin/integration/aibot/kb-list', (res) => {
      const data = res.data || []
      _kbData.length = 0
      data.forEach((item) => _kbData.push(item))
      _kbCollectCategories()

      $body.children('.list-nodata').toggleClass('hide', data.length > 0)
      _renderKbList()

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
    _renderKbList()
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
            <span className="kit-tile">
              <i className="mdi mdi-book-search-outline fs-18" />
            </span>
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
  RbAlert.create($L('确认删除此知识库？删除后使用该知识库的其他配置将不可用'), {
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
