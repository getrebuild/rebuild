/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* global autosize, ShowEnable */

const { isAdminSkill } = window

$(document).ready(() => {
  SkillList.load()

  const $kw = $('#skillKeyword')
  const $clear = $('#skillClear')

  const syncClear = () => $clear.toggleClass('hide', !_skillState.keyword && !($kw.val() || '').trim())
  const applyKeyword = () => {
    _skillState.keyword = ($kw.val() || '').trim()
    syncClear()
    _renderSkillList()
  }

  // 仅切换清除按钮，不实时过滤
  $kw.on('input', syncClear)
  $kw.on('keydown', (e) => {
    if (e.key === 'Enter') applyKeyword()
  })
  $('#skillSearch').on('click', applyKeyword)
  $clear.on('click', () => {
    $kw.val('')
    _skillState.keyword = ''
    syncClear()
    _renderSkillList()
    $kw[0].focus()
  })

  $('.J_addSkill').on('click', (e) => {
    $stopEvent(e, true)
    _editSkill()
  })
})

// ~~ Skills

const _skillsData = []
const _skillState = { keyword: '' }

const _renderSkillList = function () {
  renderRbcomp(<SkillList data={_skillsData} keyword={_skillState.keyword} />, 'skillsList')
}

class SkillList extends React.Component {
  static load() {
    const $body = $('#skillsList').closest('.aibot-skills-body')
    $.get('/admin/integration/aibot/skill-list', (res) => {
      const data = res.data || []
      _skillsData.length = 0
      data.forEach((item) => _skillsData.push(item))
      $body.children('.list-nodata').toggleClass('hide', data.length > 0)
      _renderSkillList()
    }).always(() => {
      $body.children('.spinner').addClass('hide')
    })
  }

  render() {
    const data = this.props.data || []
    if (data.length === 0) return []

    const kw = (this.props.keyword || '').toLowerCase()
    const items = data.filter((item) => {
      if (!kw) return true
      const cfg = item.config || {}
      return [item.name, cfg.description, cfg.prompt].some((v) => v && String(v).toLowerCase().includes(kw))
    })

    if (items.length === 0) {
      return (
        <tr>
          <td colSpan="3" className="text-center text-muted py-4">
            {$L('暂无匹配的技能')}
          </td>
        </tr>
      )
    }

    return items.map((item) => this._renderRow(item))
  }

  _renderRow(item) {
    const cfg = item.config || {}
    return (
      <tr key={item.id}>
        <td>
          <div className="kit-cell">
            <span className="kit-tile">
              <i className="mdi mdi-flash-outline fs-18" />
            </span>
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
    const conf = (props.item || {}).config || {}
    this.state = { ...props, prompt: conf.prompt || '' }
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
            <PromptEditor value={this.state.prompt} onChange={(v) => this.setState({ prompt: v })} />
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
    const prompt = (this.state.prompt || '').trim()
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
