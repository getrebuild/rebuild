/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* eslint-disable react/no-string-refs */

let __cropper
$(document).ready(function () {
  $createUploader(
    '#avatar-input',
    function () {
      if (__cropper) return
      renderRbcomp(<DlgCropper disposeOnHide />, function () {
        __cropper = this
      })
    },
    function (res) {
      __cropper.setImg(res.key)
    },
  )

  $('.J_email').on('click', () => renderRbcomp(<DlgChangeEmail />))
  $('.J_passwd').on('click', () => renderRbcomp(<DlgChangePasswd />))
  $('.J_temp-auth').on('click', () => {
    RbAlert.create(<strong>{$L('注意!!! 请勿向陌生人提供临时授权链接')}</strong>, $L('安全提示'), {
      type: 'danger',
      confirmText: $L('我知道了'),
      onConfirm: function () {
        this.hide()
        renderRbcomp(<DlgTempAuth />)
      },
      countdown: 5,
    })
  })

  $('.J_save').on('click', function () {
    const fullName = $val('#fullName'),
      avatarUrl = $('.avatar img').attr('data-src') || null,
      workphone = $val('#workphone')
    if (!fullName && !avatarUrl && workphone === null) {
      location.reload()
      return
    }
    if (workphone && !$regex.isTel(workphone)) {
      RbHighbar.create($L('工作电话格式不正确'))
      return
    }

    const _data = {
      metadata: { id: window.__PageConfig.userid },
    }
    if (fullName) _data.fullName = fullName
    if (workphone || workphone === '') _data.workphone = workphone
    if (avatarUrl) _data.avatarUrl = avatarUrl

    $.post('/app/entity/common-save', JSON.stringify(_data), (res) => {
      if (res.error_code === 0) location.reload()
      else RbHighbar.create(res.error_msg)
    })
  })

  const $unauth = $('.J_unauth-dingtalk, .J_unauth-wxwork, .J_unauth-feishu').on('click', () => {
    RbAlert.create($L('确认要取消授权吗？'), {
      confirm: function () {
        this.hide()
        $.post(`/settings/cancel-external-user?type=${$unauth.data('type')}`, (res) => {
          if (res.error_code === 0) {
            location.hash = 'secure'
            location.reload()
          } else {
            RbHighbar.create(res.error_msg)
          }
        })
      },
    })
  })

  $('.J_location').on('click', function () {
    const $btn = $(this).button('loading')
    $useMap(() => {
      const geo = new window.BMapGL.Geolocation()
      geo.enableSDKLocation()
      geo.getCurrentPosition(
        function (e) {
          if (this.getStatus() === window.BMAP_STATUS_SUCCESS) {
            let addr = e.address || {}
            addr = [addr.country || '', addr.province || '', addr.city || '', addr.district || '', addr.street || '', addr.street_number || '']
            RbHighbar.success($L('已允许获取位置') + ': ' + addr.join(''))
          } else {
            RbHighbar.create($L('无法获取位置'))
          }
          $btn.button('reset')
        },
        function () {
          RbHighbar.create($L('无法获取位置'))
          $(this).button('reset')
        },
      )
    })
  })

  $('.J_notification').on('click', function () {
    // https://notifications.spec.whatwg.org/#dom-notification-requestpermission
    const _Notification = window.Notification || window.mozNotification || window.webkitNotification
    if (_Notification) {
      if (_Notification.permission === 'granted') {
        const n = new _Notification($L('已允许推送通知'), {
          icon: rb.baseUrl + '/assets/img/favicon.png',
          tag: 'rbNotificationTest',
          renotify: true,
          silent: false,
        })
        n.onshow = function () {}
        n.onerror = function () {
          RbHighbar.create($L('未被允许推送通知'))
        }
      } else {
        _Notification.requestPermission().then((res) => {
          if (res === 'granted') {
            $(this).trigger('click')
          } else {
            RbHighbar.create($L('未被允许推送通知'))
          }
        })
      }
    } else {
      RbHighbar.error('BROWSER DOES NOT SUPPORT')
    }
  })

  $('.J_clearcache').on('click', function () {
    document.cookie.split(';').forEach(function (c) {
      document.cookie = c.replace(/^ +/, '').replace(/=.*/, '=;expires=' + new Date().toUTCString() + ';path=/')
    })
    localStorage.clear()
    sessionStorage.clear()
    RbHighbar.success('清除缓存成功')
  })

  // load log

  $('a.nav-link[href="#logs"]').on('click', () => {
    if ($('#logs tbody>tr').length > 0) return

    $.get('/settings/user/login-logs', (res) => {
      $(res.data).each(function (idx) {
        const $tr = $('<tr></tr>').appendTo('#logs tbody')
        $(`<td class="text-muted">${idx + 1}.</td>`).appendTo($tr)
        $('<td></td>').appendTo($tr).text(this[0].split('UTC')[0])
        $('<td></td>').appendTo($tr).text(this[1])

        const uaRich = this[2].replace(/\[TempAuth]/i, `<span class="badge badge-danger">${$L('临时授权')}</span>`)
        $(`<td>${uaRich}</td>`).appendTo($tr)
      })

      $('#logs tbody>tr').each(function () {
        const $ip = $(this).find('td:eq(2)')
        const ip = $ip.text()
        $.get(`/commons/ip-location?ip=${ip}`, (res) => {
          if (res.error_code === 0 && res.data.country !== 'N') {
            const L = res.data.country === 'R' ? $L('局域网') : [res.data.region, res.data.country].join(', ')
            $ip.text(`${ip} (${L})`)
          }
        })
      })
    })
  })

  if (location.hash === '#secure') $('.nav-tabs a:eq(1)').trigger('click')
  else if (location.hash === '#mcp') $('.nav-tabs a:eq(2)').trigger('click')
  else if (location.hash === '#logs') $('.nav-tabs a:eq(3)').trigger('click')

  // AK 管理
  _initAccessKey()

  // MCP 接入
  _renderMcpConfig()
})

// 修改密码
class DlgChangePasswd extends RbFormHandler {
  render() {
    return (
      <RbModal title={$L('修改密码')} ref={(c) => (this._dlg = c)} disposeOnHide>
        <div className="form">
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('原密码')}</label>
            <div className="col-sm-7">
              <input type="password" className="form-control form-control-sm" data-id="oldPasswd" onChange={this.handleChange} autoComplete="new-password" />
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('新密码')}</label>
            <div className="col-sm-7">
              <input type="password" className="form-control form-control-sm" data-id="newPasswd" onChange={this.handleChange} autoComplete="new-password" />
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('重复新密码')}</label>
            <div className="col-sm-7">
              <input type="password" className="form-control form-control-sm" data-id="newPasswdAgain" onChange={this.handleChange} autoComplete="new-password" />
            </div>
          </div>
          <div className="form-group row footer">
            <div className="col-sm-7 offset-sm-3" ref={(c) => (this._$btn = c)}>
              <RbAlertBox message={$L('密码修改后需要重新登录')} />
              <button className="btn btn-primary" type="button" onClick={() => this.post()}>
                {$L('确定')}
              </button>
              <button type="button" className="btn btn-link" onClick={() => this.hide()}>
                {$L('取消')}
              </button>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  post() {
    const s = this.state
    if (!s.oldPasswd) return RbHighbar.create($L('请输入原密码'))
    if (!s.newPasswd) return RbHighbar.create($L('请输入新密码'))
    if (s.newPasswd !== s.newPasswdAgain) return RbHighbar.create($L('两次输入的新密码不一致'))

    const $btn = $(this._$btn).find('.btn').button('loading')
    // eslint-disable-next-line no-undef
    $.post('/settings/user/save-passwd', JSON.stringify({ oldp: $saltText(s.oldPasswd), newp: s.newPasswd }), (res) => {
      if (res.error_code === 0) {
        // this.hide()
        RbHighbar.success($L('修改成功'))
        setTimeout(() => {
          location.replace('../user/login')
        }, 1000)
      } else {
        $btn.button('reset')
        RbHighbar.create(res.error_msg)
      }
    })
  }
}

// 修改邮箱
class DlgChangeEmail extends RbFormHandler {
  constructor(props) {
    super(props)
    this.state = { ...this.state, vcodeDisabled: false, vcodeCountdown: $L('获取验证码') }
  }

  render() {
    return (
      <RbModal title={$L('修改邮箱')} ref={(c) => (this._dlg = c)} disposeOnHide>
        <div className="form">
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('新邮箱')}</label>
            <div className="col-sm-7">
              <input type="text" className="form-control form-control-sm" data-id="newEmail" onChange={this.handleChange} />
            </div>
          </div>
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('新邮箱验证码')}</label>
            <div className="col-sm-4 pr-0">
              <input type="text" className="form-control form-control-sm" data-id="vcode" onChange={this.handleChange} />
            </div>
            <div className="col-sm-3">
              <button type="button" className="btn btn-primary btn-outline w-100 J_vcode" onClick={() => this.sendVCode()} disabled={this.state.vcodeDisabled}>
                {this.state.vcodeCountdown}
              </button>
            </div>
          </div>
          <div className="form-group row footer">
            <div className="col-sm-7 offset-sm-3" ref={(c) => (this._$btn = c)}>
              <button className="btn btn-primary" type="button" onClick={() => this.post()}>
                {$L('确定')}
              </button>
              <button type="button" className="btn btn-link" onClick={() => this.hide()}>
                {$L('取消')}
              </button>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  sendVCode() {
    const s = this.state
    if (!s.newEmail) return RbHighbar.create($L('请输入邮箱'))
    if (!$regex.isMail(s.newEmail)) return RbHighbar.create($L('邮箱格式不正确'))

    this.setState({ vcodeDisabled: true })
    $.post(`/settings/user/send-email-vcode?email=${$encode(s.newEmail)}`, (res) => {
      if (res.error_code === 0) {
        this.vcodeResend()
      } else {
        this.setState({ vcodeDisabled: false })
        RbHighbar.create(res.error_msg)
      }
    })
  }

  vcodeResend() {
    let countdown = 60
    let countdownTimer = setInterval(() => {
      this.setState({ vcodeCountdown: `${$L('重新获取')} (${--countdown})` })
      if (countdown <= 0) {
        clearInterval(countdownTimer)
        this.setState({ vcodeCountdown: $L('重新获取'), vcodeDisabled: false })
      }
    }, 1000)
  }

  post() {
    const s = this.state
    if (!s.newEmail) return RbHighbar.create($L('请输入邮箱'))
    if (!$regex.isMail(s.newEmail)) return RbHighbar.create($L('邮箱格式不正确'))
    if (!s.newEmail || !s.vcode) return RbHighbar.create($L('请输入验证码'))

    const $btn = $(this._$btn).find('.btn').button('loading')
    $.post(`/settings/user/save-email?email=${$encode(s.newEmail)}&vcode=${$encode(s.vcode)}`, (res) => {
      $btn.button('reset')
      if (res.error_code === 0) {
        this.hide()
        $('.J_email-account').text(s.newEmail)
        RbHighbar.success($L('修改成功'))
      } else {
        RbHighbar.create(res.error_msg)
      }
    })
  }
}

// 临时授权
class DlgTempAuth extends RbAlert {
  renderContent() {
    return (
      <div className="file-share rbalert-form-sm">
        <div className="form-group mb-5">
          <label className="text-dark text-bold">{$L('临时授权链接')}</label>
          <div className="input-group input-group-sm">
            <input className="form-control form-control-sm bg-transparent text-dark" value={this.state.tempUrl || ''} readOnly onClick={(e) => $(e.target).select()} />
            <span className="input-group-append">
              <button type="button" className="btn btn-secondary" ref={(c) => (this._$copy = c)} title={$L('复制')}>
                <i className="icon mdi mdi-content-copy" />
              </button>
            </span>
          </div>
          <p className="form-text text-danger">
            <i className="icon mdi mdi-alert mr-1" />
            {$L('通过临时授权链接可登录你的账号，请勿向陌生人提供')}
          </p>
        </div>
      </div>
    )
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()

    $.post('/settings/user/temp-auth', (res) => {
      this.setState({ tempUrl: res.data })
      $(this._$copy).on('click', () => {
        $clipboard2(this._$copy, this.state.tempUrl)
      })
    })
  }
}

// 头像裁剪
class DlgCropper extends RbModalHandler {
  constructor(props) {
    super(props)
    this.state.inLoad = true
  }

  render() {
    return (
      <RbModal title={$L('修改头像')} ref={(c) => (this._dlg = c)} width="550" onHide={() => (__cropper = null)}>
        <div className="m-1">
          <div className={this.state.inLoad ? 'rb-loading rb-loading-active' : null} style={{ height: 400, overflow: 'hide' }}>
            {this.state.img && <img src={`${rb.baseUrl}/filex/img/${this.state.img}?temp=true`} ref={(c) => (this._avatar = c)} style={{ maxWidth: '100%' }} />}
            {this.state.inLoad && <RbSpinner />}
          </div>
          <div className="mt-3">
            <button type="button" className="btn btn-primary w-100 btn-lg" onClick={this.post} ref={(c) => (this._btn = c)}>
              {$L('修改')}
            </button>
          </div>
        </div>
      </RbModal>
    )
  }

  componentDidMount() {
    if (this.state.img) this.setImg(this.state.img)
  }

  setImg(img) {
    this.setState({ img: img }, () => {
      const that = this
      $(this._avatar).cropper({
        aspectRatio: 1,
        viewMode: 0,
        checkOrientation: false,
        ready() {
          that.setState({ inLoad: false })
        },
      })
      this.__cropper = $(this._avatar).data('cropper')
    })
  }

  post = () => {
    const data = this.__cropper.getData()
    const xywh = [~~data.x, ~~data.y, ~~data.width, ~~data.height].join(',')
    $(this._btn).button('loading')
    $.post(`/account/user-avatar-update?avatar=${$encode(this.state.img)}&xywh=${xywh}`, () => location.reload())
  }
}

// Access Key 管理
let _hasAk = false

function _initAccessKey() {
  $.get('/settings/access-token/status', (res) => {
    if (res.error_code === 0 && res.data.hasToken) {
      _hasAk = true
      $('.J_ak-generate').text($L('重置'))
    }
  })

  $('.J_ak-generate').on('click', () => {
    if (_hasAk) {
      // 已有秘钥：提供重置/删除选项
      RbAlert.create($L('重置后原秘钥立即失效，确认重置吗？'), {
        confirmText: $L('重置'),
        cancelText: $L('删除'),
        onConfirm: function () {
          this.hide()
          _generateAk()
        },
        onCancel: function () {
          this.hide()
          _revokeAk()
        },
        countdown: 5,
        onRendered: function () {
          $(this._$cancel).removeClass('btn-secondary').addClass('btn-outline btn-danger').attr('disabled', true)
          setTimeout(() => $(this._$cancel).attr('disabled', false), 5000)
        },
      })
    } else {
      RbAlert.create(<strong>{$L('注意!!! 请勿将个人秘钥分享给他人')}</strong>, $L('安全提示'), {
        type: 'danger',
        confirmText: $L('我知道了'),
        onConfirm: function () {
          this.hide()
          _generateAk()
        },
        countdown: 5,
      })
    }
  })
}

const _generateAk = function () {
  $.post('/settings/access-token/generate', (res) => {
    if (res.error_code === 0) {
      renderRbcomp(<DlgAccessKey token={res.data.token} />)
      _hasAk = true
      $('.J_ak-generate').text($L('重置'))
    } else {
      RbHighbar.create(res.error_msg)
    }
  })
}

const _revokeAk = function () {
  $.post('/settings/access-token/revoke', (res) => {
    if (res.error_code === 0) {
      RbHighbar.success($L('个人秘钥已删除'))
      _hasAk = false
      $('.J_ak-generate').text($L('获取'))
    } else {
      RbHighbar.create(res.error_msg)
    }
  })
}

// AK 显示弹窗
// eslint-disable-next-line no-unused-vars
class DlgAccessKey extends RbAlert {
  renderContent() {
    return (
      <div className="file-share rbalert-form-sm">
        <div className="form-group mb-5">
          <label className="text-dark text-bold">{$L('个人秘钥仅显示一次请复制保存')}</label>
          <div className="input-group input-group-sm">
            <input className="form-control form-control-sm bg-transparent text-dark" value={this.props.token || ''} readOnly onClick={(e) => $(e.target).select()} />
            <span className="input-group-append">
              <button type="button" className="btn btn-secondary" ref={(c) => (this._$copy = c)} title={$L('复制')}>
                <i className="icon mdi mdi-content-copy" />
              </button>
            </span>
          </div>
          <p className="form-text text-danger">
            <i className="icon mdi mdi-alert mr-1" />
            {$L('通过个人秘钥可以访问你的数据，请勿将秘钥分享给他人')}
          </p>
        </div>
      </div>
    )
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()

    $(this._$copy).on('click', () => {
      $clipboard2(this._$copy, this.props.token)
    })
  }
}

// MCP 接入配置
const _renderMcpConfig = function () {
  const mcpUrl = (rb.homeUrl || location.origin + (rb.baseUrl || '') + '/') + 'gw/mcp/sse'
  const buildInstruction = function (ak) {
    return [
      '请帮我配置 rebuild MCP 服务，配置信息如下：',
      '',
      '【MCP 配置信息】',
      '- Server 名称：rebuild',
      '- 传输协议：Streamable HTTP（MCP 2025-03-26）',
      `- URL：${mcpUrl}`,
      `- 请求头：Authorization: Bearer ${ak}`,
      '',
      '注：以上包含我的个人秘钥，仅用于本次配置，请勿输出到代码仓库或公开日志。若已配置过同名且地址/密钥一致的 MCP，可直接跳过；若新增配置后需重载工具列表，请先提示我重启应用或新开对话。',
    ].join('\n')
  }

  const $mcp = $('.J_mcpConfig')
  let accessKey = null
  let generating = false

  // AK 先占位，点击复制时再获取；同一次访问内复用
  const copyInstruction = function (target) {
    const doCopy = function (ak) {
      const text = buildInstruction(ak)
      // 获取到秘钥后，占位处同步显示
      $mcp.find('pre').text(text)
      $clipboard2(target, text)
      RbHighbar.success($L('接入指令已复制，发送给 AI 客户端即可'))
    }
    if (accessKey) return doCopy(accessKey)
    if (generating) return
    generating = true
    $.post('/settings/access-token/generate', (res) => {
      generating = false
      if (res.error_code === 0 && res.data && res.data.token) {
        accessKey = res.data.token
        _hasAk = true
        $('.J_ak-generate').text($L('重置'))
        doCopy(accessKey)
      } else {
        RbHighbar.error($L('获取个人秘钥失败，请稍后重试'))
      }
    })
  }

  renderRbcomp(<CodeViewport code={buildInstruction('<个人秘钥>')} onCopy={(e) => copyInstruction(e.currentTarget)} />, $mcp[0])
}
