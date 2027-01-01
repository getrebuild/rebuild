/* eslint-disable no-undef */
/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* eslint-disable no-unused-vars */
/* global EasyMDE, autosize */

// ~~ Modal 兼容子元素和 iFrame
class RbModal extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  render() {
    const props = this.props
    const style2 = { maxWidth: ~~(props.width || 680) }
    if (props.useWhite || props.maximize) {
      style2.maxWidth = this.state._maximize ? '100%' : null
      if (!style2.maxWidth && props.width) style2.maxWidth = ~~props.width
    }
    if (props.height) {
      style2.height = ~~props.height
    }

    let modalClazz = props.useWhite ? 'modal rbmodal use-white' : `modal rbmodal colored-header colored-header-${props.colored || 'primary'}`
    let modalDialogClazz = `modal-dialog ${props.useWhite && 'modal-xl'} ${props.className || ''} ${this.state._maximize && 'modal-dialog-maximize'}`
    if (props.useScrollable) modalDialogClazz += ' modal-dialog-scrollable'
    if (props.centered) modalDialogClazz += ' modal-dialog-centered'

    return (
      <div
        className={modalClazz}
        style={props.zIndex ? { zIndex: props.zIndex } : null}
        aria-modal="true"
        tabIndex="-1"
        ref={(c) => {
          this._rbmodal = c
          this._element = c
        }}>
        <div className={modalDialogClazz} style={style2}>
          <div className="modal-content" style={style2}>
            <div
              className={`modal-header ${props.useWhite ? '' : 'modal-header-colored'}`}
              onDoubleClick={(e) => {
                if (this.props.maximize) {
                  $stopEvent(e, true)
                  this.setState({ _maximize: !this.state._maximize })
                }
              }}>
              {props.icon && <i className={`icon zmdi zmdi-${props.icon}`} />}
              <h3 className="modal-title">{props.title || ''}</h3>

              {props.url && props.urlOpenInNew && (
                <a className="close s fs-17" href={props.url} target="_blank" title={$L('在新页面打开')}>
                  <span className="zmdi zmdi-open-in-new down-2" />
                </a>
              )}
              {this.props.maximize && (
                <button
                  className="close md-close J_maximize"
                  type="button"
                  title={this.state._maximize ? $L('向下还原') : $L('最大化')}
                  onClick={() => this.setState({ _maximize: !this.state._maximize })}
                  style={{ marginTop: -9 }}>
                  <span className="mdi mdi-window-maximize" />
                </button>
              )}
              <button className="close" type="button" onClick={() => this.hide()} title={`${$L('关闭')} (ESC)`}>
                <span className="zmdi zmdi-close" />
              </button>
            </div>

            {this.renderContent()}
          </div>
        </div>
      </div>
    )
  }

  renderContent() {
    const iframe = !this.props.children // No child
    return (
      <div className={`modal-body ${iframe ? 'iframe rb-loading' : ''} ${iframe && this.state.frameLoad !== false ? 'rb-loading-active' : ''}`}>
        {this.props.children || <iframe src={this.props.url} frameBorder="0" scrolling="no" onLoad={() => this.resize()} />}
        {iframe && <RbSpinner />}
      </div>
    )
  }

  componentDidMount() {
    const $root = $(this._rbmodal)
      .modal({
        show: true,
        backdrop: this.props.backdrop === false ? false : 'static',
        keyboard: true,
      })
      .on('hidden.bs.modal', () => {
        if (this.props.disposeOnHide === true) {
          $root.modal('dispose')
          $unmount($root.parent(), 0, null, this.props.__root18)
        }
      })
  }

  show() {
    $(this._rbmodal).modal('show')
    typeof this.props.onShow === 'function' && this.props.onShow(this)
  }

  hide() {
    $(this._rbmodal).modal('hide')
    typeof this.props.onHide === 'function' && this.props.onHide(this)
  }

  resize() {
    if (this.props.children) return

    const $root = $(this._rbmodal)
    $setTimeout(
      () => {
        const $iframe = $root.find('iframe')
        let height = $iframe.contents().find('.main-content').outerHeight()
        if (height === 0) height = $iframe.contents().find('body').height()
        // else height += 45 // .main-content's padding
        $root.find('.modal-body').height(height)
        this.setState({ frameLoad: false })
      },
      20,
      'RbModal-resize',
    )
  }

  // -- Usage
  /**
   * @param {*} url
   * @param {*} title
   * @param {*} option
   */
  static create(url, title, option) {
    // URL prefix
    if (url.substr(0, 1) === '/' && rb.baseUrl) url = rb.baseUrl + url

    option = option || {}
    option.disposeOnHide = option.disposeOnHide === true // default false
    this.__HOLDERs = this.__HOLDERs || {}

    const that = this
    if (option.disposeOnHide === false && !!that.__HOLDERs[url]) {
      that.__HOLDER = that.__HOLDERs[url]
      that.__HOLDER.show()
      that.__HOLDER.resize()
    } else {
      renderRbcomp(
        <RbModal url={url} urlOpenInNew={option.urlOpenInNew} title={title} width={option.width} height={option.height} disposeOnHide={option.disposeOnHide} zIndex={option.zIndex} />,
        function () {
          that.__HOLDER = this
          if (option.disposeOnHide === false) that.__HOLDERs[url] = this
        },
      )
    }
  }

  /**
   * @param {*} url
   */
  static hide(url) {
    this.__HOLDERs = this.__HOLDERs || {}
    if (url) {
      const found = this.__HOLDERs[rb.baseUrl + url] || this.__HOLDERs[url]
      found && found.hide()
    } else if (this.__HOLDER) {
      this.__HOLDER.hide()
    }
  }

  /**
   * @param {*} url
   */
  static resize(url) {
    this.__HOLDERs = this.__HOLDERs || {}
    if (url) this.__HOLDERs[url] && this.__HOLDERs[url].resize()
    else if (this.__HOLDER) this.__HOLDER.resize()
  }
}

// ~~ 渐变横幅弹窗
class RbHeroModal extends RbModal {
  render() {
    const props = this.props
    return (
      <div
        className="modal fade rbmodal rbheromodal"
        aria-modal="true"
        tabIndex="-1"
        ref={(c) => {
          this._rbmodal = c
          this._element = c
        }}>
        <div className="modal-dialog modal-dialog-centered" style={{ maxWidth: ~~(props.width || 551) }}>
          <div className="modal-content">
            <div className="rbheromodal-hero">
              <span className="rbheromodal-close" onClick={() => this.hide()} title={`${$L('关闭')} (ESC)`}>
                <i className="zmdi zmdi-close" />
              </span>
              {props.icon && <div className="rbheromodal-icon">{props.icon}</div>}
              <h3>{props.title || ''}</h3>
              {props.subtitle && <p>{props.subtitle}</p>}
            </div>
            <div className="rbheromodal-card">{props.children}</div>
            {props.footer && <div className="rbheromodal-footer">{props.footer}</div>}
          </div>
        </div>
      </div>
    )
  }

  // -- Usage
  /**
   * @param {*} props { icon, title, subtitle, width, footer, children }
   */
  static show(props) {
    renderRbcomp(<RbHeroModal {...props} disposeOnHide />)
  }
}

// ~~ Modal 处理器
class RbModalHandler extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  show = (state, cb) => {
    const callback = () => {
      // eslint-disable-next-line react/no-string-refs
      const dlg = this._dlg || this.refs['dlg']
      if (dlg) dlg.show()
      typeof cb === 'function' && cb(this)
    }
    if (state && $type(state) === 'object') this.setState(state, callback)
    else callback()
  }

  hide = (e) => {
    if (e && e.target && $(e.target).attr('disabled')) return
    // eslint-disable-next-line react/no-string-refs
    const dlg = this._dlg || this.refs['dlg']
    if (dlg) dlg.hide()
  }
}

// ~~ FormModal 处理器
class RbFormHandler extends RbModalHandler {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  handleChange = (e, cb) => {
    const target = e.target
    const name = target.dataset.id || target.name
    if (!name) return

    const val = target.type === 'checkbox' ? target.checked : target.value
    const s = {}
    s[name] = val
    this.setState(s, cb)
    this.handleChangeAfter(name, val)
  }

  handleChangeAfter(name, value) {
    // NOOP
  }

  componentWillUnmount() {
    if (this.__select2) {
      __destroySelect2(this.__select2)
      this.__select2 = null
    }
  }

  disabled(d, preventHide) {
    this._dlg && _preventHide(d, preventHide, this._dlg._element)

    if (d === true) $(this._btns).find('.btn').button('loading')
    else $(this._btns).find('.btn').button('reset')
  }
}

// ~~ 列表选择弹窗
// @see SelectReport
class SelectList extends React.Component {
  render() {
    const props = this.props
    return (
      <div className={`modal select-list ${props.modalClazz || ''}`} ref={(c) => (this._dlg = c)} tabIndex="-1">
        <div className="modal-dialog modal-dialog-centered">
          <div className="modal-content">
            <div className="modal-header pb-0">
              <button className="close" type="button" onClick={this.hide} title={`${$L('关闭')} (ESC)`}>
                <i className="zmdi zmdi-close" />
              </button>
            </div>
            <div className="modal-body">
              {props.title && <h5 className="mt-0 text-bold">{props.title}</h5>}
              {props.children || this.renderList()}
            </div>
          </div>
        </div>
      </div>
    )
  }

  renderList() {
    return (
      <div>
        <ul className="list-unstyled">{(this.props.data || []).map((item, idx) => this.renderItem(item, idx))}</ul>
      </div>
    )
  }

  renderItem(item, idx) {
    return (
      <li key={item.id || idx}>
        <a className="text-truncate" onClick={() => this._handleClick(item)}>
          {item.text || item.name}
          <i className="zmdi zmdi-check" />
        </a>
      </li>
    )
  }

  _handleClick = (item) => {
    this.hide()
    typeof this.props.call === 'function' && this.props.call(item)
  }

  componentDidMount() {
    const $root = $(this._dlg).modal({ show: true, keyboard: true })
    if (this.props.disposeOnHide === true) {
      $root.on('hidden.bs.modal', () => {
        $root.modal('dispose')
        $unmount($root.parent())
      })
    }
  }

  hide = () => $(this._dlg).modal('hide')
  show = () => $(this._dlg).modal('show')
}

// ~~ 提示框
class RbAlert extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  render() {
    const style1 = {}
    const style2 = {}
    if (this.props.zIndex || this._zIndex) style1.zIndex = this.props.zIndex || this._zIndex
    if (this.props.width) style2.maxWidth = ~~this.props.width

    return (
      <div
        className={`modal rbalert ${this.props.className || ''}`}
        aria-modal="true"
        style={style1}
        tabIndex="-1"
        ref={(c) => {
          this._dlg = c
          this._element = c
        }}>
        <div className={`modal-dialog modal-dialog-centered ${this.props.useScrollable && 'modal-dialog-scrollable'}`} style={style2}>
          <div className="modal-content">
            <div className="modal-header pb-0">
              <button className="close" type="button" onClick={() => this.hide()} title={`${$L('关闭')} (ESC)`}>
                <span className="zmdi zmdi-close" />
              </button>
            </div>
            <div className="modal-body">{this.props.type === 'clear' ? this.props.message : this.renderContent()}</div>
          </div>
        </div>
      </div>
    )
  }

  renderContent() {
    const type = this.props.type || 'primary'
    let icon = this.props.icon
    if (!icon) icon = type === 'danger' ? 'alert-triangle' : type === 'primary' ? 'help-outline' : 'alert-circle-o'

    const _onCancel = (this.props.onCancel || this.props.cancel || this.hide).bind(this)
    const _onConfirm = (this.props.onConfirm || this.props.confirm || this.hide).bind(this)

    return (
      <div className="text-center ml-6 mr-6">
        <div className={`text-${type}`}>
          <i className={`modal-main-icon zmdi zmdi-${icon}`} />
        </div>

        {this.props.title && <h4 className="mb-2 mt-3">{this.props.title}</h4>}
        <div className={this.props.title ? '' : 'mt-3'}>
          <div>{this.props.message}</div>
        </div>

        <div className="mt-4 mb-3">
          <button disabled={this.state.disabled} className="btn btn-space btn-secondary" type="button" onClick={_onCancel} ref={(c) => (this._$cancel = c)}>
            {this.props.cancelText || $L('取消')}
          </button>
          <button disabled={this.state.disabled} className={`btn btn-space btn-${type}`} type="button" onClick={_onConfirm} ref={(c) => (this._$btn = c)}>
            {this.props.confirmText || $L('确定')}
          </button>
        </div>
      </div>
    )
  }

  componentDidMount() {
    const that = this
    const $root = $(this._dlg)
      .modal({ show: true, keyboard: true })
      .on('hidden.bs.modal', function () {
        $root.modal('dispose')
        $unmount($root.parent())
        // v4.2
        typeof that.props.onHide === 'function' && that.props.onHide()
      })

    if (this.props.countdown > 0) {
      $countdownButton($(this._$btn), this.props.countdown)
    }
  }

  componentWillUnmount() {
    if (this.__select2) {
      __destroySelect2(this.__select2)
      this.__select2 = null
    }
  }

  hide(forceHide) {
    if (forceHide) $(this._dlg).off('hide.bs.modal')
    $(this._dlg).modal('hide')
  }

  disabled(d, preventHide) {
    d = d === true
    // 带有 tabIndex=-1 导致 select2 组件搜索框无法搜索???
    this.setState({ disabled: d }, () => _preventHide(d, preventHide, this._dlg))
  }

  // -- Usage
  /**
   * @param {*} message
   * @param {*} titleOrOption
   * @param {*} option
   */
  static create(message, titleOrOption, option) {
    if (typeof titleOrOption === 'object') {
      option = titleOrOption
      titleOrOption = null
    }

    option = option || {}
    const props = { ...option, title: titleOrOption, message: message }
    renderRbcomp(<RbAlert {...props} />, null, option.onRendered || option.call)
  }
}

// Free Tips
class RbAlertFree43 extends RbAlert {
  renderContent() {
    const props = this.props
    return (
      <div className="text-center p-2">
        <div>
          <h4 className="m-0 mb-2 text-bold" style={{ fontSize: '1.538rem', marginTop: -5 }}>
            {props.title || $L('升级后使用')}
          </h4>
          <div className="link">{props.message}</div>
        </div>
        <div className="mt-4 mb-1">
          <a className="btn btn-dark btn-pill btn-lg w-100" target="_blank" href={props.btnLink || 'https://getrebuild.com/market/go/buy-26a'}>
            {props.btnText || $L('立即升级')}
          </a>
        </div>
      </div>
    )
  }

  static create(message) {
    if (window.top !== window.self && parent.RbAlertFree43) {
      parent.RbAlertFree43.create(message)
    } else {
      if (!message) message = $L('免费版不支持此功能 [(查看详情)](https://getrebuild.com/docs/rbv-features)')
      if (typeof message === 'string') message = WrapHtml(message)
      renderRbcomp(<RbAlertFree43 message={message} width="480" />)
    }
  }

  // v4.5.1
  static createSupportExpire45(message) {
    if (window.top !== window.self && parent.RbAlertFree43) {
      parent.RbAlertFree43.createSupportExpire45(message)
    } else {
      const vn = (message.match(/vn=(VN-[\w]+)/) || [])[1]
      const url = 'https://getrebuild.com/buy-license?type=fw&vn=' + (vn || '')
      renderRbcomp(<RbAlertFree43 message={WrapHtml(message)} title={$L('技术支持服务提醒')} btnText={$L('立即续费')} btnLink={url} width="480" />)
    }
  }
}

function _preventHide(d, preventHide, dlg) {
  if (d && preventHide) {
    $(dlg).find('.close').attr('disabled', true)
    $(dlg)
      .off('hide.bs.modal')
      .on('hide.bs.modal', function () {
        if (event && event.target && $(event.target).hasClass('zmdi-close')) {
          RbHighbar.create($L('请等待请求执行完毕'))
        }
        return false
      })
  } else if (!d) {
    $(dlg).find('.close').attr('disabled', false)
    $(dlg)
      .off('hide.bs.modal')
      .on('hide.bs.modal', function () {
        return true
      })
  }
}

// ~~ 顶部提示条
class RbHighbar extends React.Component {
  constructor(props) {
    super(props)
    this.state = { animatedClass: 'slideInDown' }
    const n = $('.rbhighbar').length
    if (n > 0 && n < 5) this._offsetTop = n * 62
  }

  render() {
    let icon = this.props.type === 'success' ? 'check' : 'info-outline'
    icon = this.props.type === 'danger' ? 'close-circle-o' : icon

    return (
      <div ref={(c) => (this._element = c)} className={`rbhighbar animated faster ${this.state.animatedClass}`} style={{ top: this._offsetTop || 0 }}>
        <div className={`alert alert-dismissible alert-${this.props.type || 'warning'} mb-0`}>
          <button className="close" type="button" onClick={this.close} title={$L('关闭')}>
            <i className="zmdi zmdi-close" />
          </button>
          <div className="icon">
            <i className={`zmdi zmdi-${icon}`} />
          </div>
          <div className="message pl-0">{this.props.message}</div>
        </div>
      </div>
    )
  }

  componentDidMount() {
    setTimeout(() => this.close(), this.props.timeout || 3000)
  }

  close = () => {
    this.setState({ animatedClass: 'fadeOut' })
    setTimeout(() => $unmount($(this._element).parent(), 20), 200)
    setTimeout(() => {
      $('.rbhighbar').each(function () {
        const top = ~~($(this).css('top') || '0').replace('px', '')
        if (top >= 62) $(this).animate({ top: top - 62 }, 100)
      })
    }, 100)
  }

  // -- Usage
  /**
   * @param {*} message
   * @param {*} option
   */
  static create(message, option) {
    if (window.top !== window.self && parent.RbHighbar) {
      parent.RbHighbar.create(message, option)
    } else {
      option = option || {}
      renderRbcomp(<RbHighbar message={message} type={option.type} timeout={option.timeout} />)
    }
  }

  /**
   * @param {*} message
   * @param {*} option
   */
  static createl(message, option) {
    return RbHighbar.create($L(message), option)
  }

  /**
   * @param {*} message
   */
  static success(message) {
    RbHighbar.create(message || $L('操作成功'), { type: 'success' })
  }

  /**
   * @param {*} message
   */
  static error(message) {
    RbHighbar.create(message || $L('系统繁忙，请稍后重试'), { type: 'danger', timeout: 5000 })
  }
}

const __TypeIcons = {
  'success': 'check',
  'danger': 'close-circle-o',
  'warning': 'alert-circle-o',
  'primary': 'info-outline',
  'info': 'help-outline',
}
// ~~ 提示条
class RbAlertBox extends React.Component {
  render() {
    const props = this.props
    const type = (props || {}).type || 'warning'
    let icon = props.icon
    if (!icon) icon = __TypeIcons[type] || 'info-outline'

    return (
      <div className={`alert alert-icon alert-icon-border alert-sm alert-${type} ${props.unclose ? '' : 'alert-dismissible'} ${props.className || ''}`} ref={(c) => (this._element = c)}>
        <div className="icon">
          <i className={`zmdi zmdi-${icon}`} />
        </div>
        <div className="message">
          {props.unclose ? null : (
            <a className="close" onClick={() => this._handleClose()} title={$L('关闭')} data-dismiss="alert">
              <i className="zmdi zmdi-close" />
            </a>
          )}
          <div>{props.message || 'INMESSAGE'}</div>
        </div>
      </div>
    )
  }

  _handleClose() {
    // $unmount($(this._element).parent(), 10, true)
    typeof this.props.onClose === 'function' && this.props.onClose()
  }
}

// ~~ 加载动画 @see spinner.html
function RbSpinner({ fully }) {
  const spinner = <div className="spinner" />

  if (fully === true) return <div className="rb-loading rb-loading-active">{spinner}</div>
  return spinner
}

// ~~ 无值
function NoValue({ text }) {
  return <span className="text-muted">{text || $L('无')}</span>
}

// ~~ 自定义滚动条容器
class RbScroller extends React.Component {
  componentDidMount() {
    const props = this.props
    this._osInstance = window.OverlayScrollbarsGlobal.OverlayScrollbars(
      {
        target: this._$host,
        elements: { viewport: this._$viewport, content: this._$viewport },
      },
      Object.assign({ scrollbars: { theme: 'os-theme-rb', clickScroll: 'instant', autoHide: 'leave' } }, props.options),
      props.events,
    )
  }

  componentWillUnmount() {
    this._osInstance && this._osInstance.destroy()
    this._osInstance = null
  }

  osInstance() {
    return this._osInstance
  }

  viewport() {
    return this._osInstance ? this._osInstance.elements().viewport : this._$viewport
  }

  update(force) {
    this._osInstance && this._osInstance.update(force)
  }

  render() {
    const props = this.props
    return (
      <div className={props.className} style={props.style} data-overlayscrollbars-initialize ref={(c) => (this._$host = c)}>
        <div data-overlayscrollbars-contents ref={(c) => (this._$viewport = c)}>
          {props.children}
        </div>
        {props.overlay}
      </div>
    )
  }
}

// ~~ 用户选择器
class UserSelector extends React.Component {
  constructor(props) {
    super(props)
    this.state = { selected: props.selected || [], collapsedItems: [], treeMode: false }

    this._cached = {}
    this._useTabs = []
    if (props.hideUser !== true) this._useTabs.push(['User', $L('用户')])
    if (props.hideDepartment !== true) this._useTabs.push(['Department', $L('部门')])
    if (props.hideRole !== true && rb.isAdminUser) this._useTabs.push(['Role', $L('角色')]) // v3.2 Only admin
    if (props.hideTeam !== true) this._useTabs.push(['Team', $L('团队')])

    // 默认显示
    this.state.tabType = this._useTabs[0] ? this._useTabs[0][0] : null
  }

  render() {
    let isUserType = this.state.tabType === 'User'
    let inResult
    if (!this.state.items) {
      inResult = <li className="select2-results__option un-hover text-muted">{$L('搜索中')}</li>
    } else if (this.state.items.length === 0) {
      inResult = <li className="select2-results__option un-hover">{$L('未找到结果')}</li>
    } else if (this.state.treeMode && this.state.tabType === 'Department') {
      inResult = this._renderDeptTree(this.state.items, 0)
    } else {
      inResult = this.state.items.map((item) => {
        return (
          <li key={item.id} className={`select2-results__option ${item.subtext && 'subtext'}`} data-id={item.id} onClick={(e) => this.clickItem(e)}>
            <i className={`zmdi ${!this.props.hideSelection && this.containsItem(item.id) ? ' zmdi-check' : ''}`} />
            {isUserType && <img src={`${rb.baseUrl}/account/user-avatar/${item.id}`} className="avatar" alt="Avatar" />}
            <span className="text">
              {item.text}
              {item.subtext && <em>{item.subtext}</em>}
            </span>
          </li>
        )
      })
    }

    const dropdownMenu = (
      <div className="dropdown-menu">
        <div className="selector-search">
          <div>
            <input
              type="search"
              className="form-control search"
              placeholder={$L('输入关键词搜索')}
              value={this.state.query || ''}
              ref={(c) => (this._$input = c)}
              onChange={(e) => this.search(e)}
              onKeyDown={(e) => this._keyEvent(e)}
            />
          </div>
        </div>
        <div className="tab-container m-0">
          <ul className={`nav nav-tabs nav-tabs-classic ${this._useTabs.length < 2 ? 'hide' : ''} ${this._useTabs.length > 4 ? 'w5' : ''}`}>
            {this._useTabs.map((item) => {
              return (
                <li className="nav-item" key={`t-${item[0]}`}>
                  <a onClick={() => this.switchTab(item[0])} className={`nav-link ${this.state.tabType === item[0] ? ' active' : ''}`}>
                    {item[1]}
                  </a>
                </li>
              )
            })}
          </ul>
          <div className="tab-content">
            <div className="tab-pane active">
              <div className="rb-scroller" ref={(c) => (this._$scroller = c)}>
                <ul className="select2-results__options">{inResult}</ul>
                {this.props.allowFieldInput && this.state.tabType === 'FIELDS' && (
                  <div className="selector-field-input">
                    <input
                      type="text"
                      placeholder={$L('输入字段')}
                      onKeyDown={(e) => {
                        if (e.keyCode !== 13) return
                        e.preventDefault()

                        const paths = e.target.value
                          .split(/[,，;；]/)
                          .map((s) => s.trim())
                          .filter((s) => s)
                        e.target.value = ''
                        if (paths.length === 0) return

                        let selected = [...this.state.selected]
                        paths.forEach((p) => {
                          if (!selected.find((x) => x.id === p)) selected.push({ id: p, text: p })
                        })
                        if (this.props.multiple === false) selected = [selected[selected.length - 1]]
                        this.setState({ selected })
                      }}
                    />
                  </div>
                )}
              </div>
            </div>
          </div>
        </div>
      </div>
    )

    // Mix select2 and dropdown
    // data-reference="parent" data-offset="1,26"
    return (
      <span className="select2 select2-container select2-container--default user-selector" title={this.props.title || null}>
        <span className="selection">
          {this.props.compToggle ? (
            <span ref={(c) => (this._$dropdownParent = c)}>
              {this.props.compToggle}
              {dropdownMenu}
            </span>
          ) : (
            <div className="select2-selection select2-selection--multiple">
              <div className="select2-selection__rendered" ref={(c) => (this._$dropdownParent = c)}>
                {this.props.allowClear !== false && this.state.selected.length > 0 && (
                  <span className="select2-selection__clear" onClick={() => this.clearSelection()}>
                    &times;
                  </span>
                )}
                {this.state.selected.map((item) => {
                  return (
                    <span key={item.id} className="select2-selection__choice" title={item.text}>
                      <span className="select2-selection__choice__remove" data-id={item.id} onClick={(e) => this.removeItem(e)}>
                        &times;
                      </span>
                      {item.text}
                    </span>
                  )
                })}
                <span className="select2-selection__choice abtn" data-toggle="dropdown">
                  <a>
                    <i className="zmdi zmdi-plus" /> {this.props.multiple === false ? $L('选择') : $L('添加')}
                  </a>
                </span>
                {dropdownMenu}
              </div>
            </div>
          )}
        </span>
      </span>
    )
  }

  componentDidMount() {
    $(this._$scroller).perfectScrollbar()

    const that = this
    $(this._$dropdownParent).on({
      'shown.bs.dropdown': function () {
        // 初始化
        if (!that.state.items) that.switchTab()
        that._$input && that._$input.focus()
        $(that._$scroller).find('li.active').removeClass('active')
      },
      'hide.bs.dropdown': function (e) {
        if (!e.clickEvent || !e.clickEvent.target) return
        const $target = $(e.clickEvent.target)
        if ($target.hasClass('dropdown-menu') || $target.parents('.dropdown-menu').length === 1) {
          if (that.props.multiple === false) {
            if (!($target.hasClass('select2-results__options') || $target.parents('.select2-results__options').length === 1)) return false
          } else {
            return false
          }
        }
      },
    })

    this.props.defaultValue && this._renderValue(this.props.defaultValue)
  }

  _renderValue(value) {
    let s = value
    if ($type(s) === 'string') s = s.split(',')

    $.post('/commons/search/user-selector', JSON.stringify(s), (res) => {
      if (res.error_code === 0 && res.data.length > 0) {
        this.setState({ selected: res.data })
      }
    })
  }

  componentDidUpdate(prevProps, prevState) {
    if (this._$scroller && (prevState.tabType !== this.state.tabType || prevState.items !== this.state.items)) {
      $(this._$scroller).perfectScrollbar('update')
    }
  }

  componentWillUnmount() {
    $(this._$scroller).perfectScrollbar('destroy')
  }

  UNSAFE_componentWillReceiveProps(props) {
    this.setState({ selected: props.selected || this.state.selected })
  }

  clearSelection() {
    this.setState({ selected: [] }, () => {
      typeof this.props.onClearSelection === 'function' && this.props.onClearSelection()
    })
  }

  switchTab(type) {
    type = type || this.state.tabType
    const q = this.state.query || ''
    const treeMode = type === 'Department' && q.trim() === ''
    const ckey = `${type}-${treeMode ? 'tree' : 'flat'}-${q}`

    this.setState({ tabType: type, items: this._cached[ckey], treeMode: treeMode }, () => {
      if (!this._cached[ckey]) {
        let url = `/commons/search/users?type=${type}&q=${$encode(q)}`
        if (treeMode) url += '&tree=true'
        if (this.props.requestAtAll) url += '&atall=true'
        if (this.props.requestAtAibot) url += '&aibot=true'
        $.get(url, (res) => {
          this._cached[ckey] = res.data
          this.switchTab(type)
        })
      }
      $(this._$scroller).perfectScrollbar('update')
    })
  }

  _renderDeptTree(items, depth) {
    const rows = []
    items.forEach((item) => {
      const hasChildren = item.children && item.children.length > 0
      const collapsed = this.state.collapsedItems.contains(item.id)

      rows.push(
        <li key={item.id} className="select2-results__option" data-id={item.id} onClick={(e) => this.clickItem(e)}>
          <i className={`zmdi ${!this.props.hideSelection && this.containsItem(item.id) ? ' zmdi-check' : ''}`} />
          <span className="text" style={{ paddingLeft: 0 + Math.min(depth, 8) * 14 }}>
            <span className={`dept-toggle ${collapsed ? '' : 'open'} ${hasChildren ? '' : 'no-child'}`} onClick={(e) => this.toggleDeptItem(e, item.id)}>
              <i className="zmdi zmdi-chevron-right" />
            </span>
            {item.text}
          </span>
        </li>,
      )

      if (hasChildren && !collapsed) {
        rows.push(this._renderDeptTree(item.children, depth + 1))
      }
    })
    return rows
  }

  toggleDeptItem(e, id) {
    $stopEvent(e)

    const collapsedItems = this.state.collapsedItems.slice()
    collapsedItems.toggle(id)
    this.setState({ collapsedItems: collapsedItems }, () => {
      $(this._$scroller).perfectScrollbar('update')
    })
  }

  _tryActive($active, $el) {
    if ($el && $el.length === 1) {
      $active.removeClass('active')
      $el.addClass('active')

      const st = $(this._$scroller).scrollTop()
      const et = $el.position().top
      if (et >= 0) {
        const top = et + st - (222 - 36) // maxHeight - elementHeight
        if (top > 0) $(this._$scroller).scrollTop(top)
      } else {
        const top = st + et
        if (top >= 0) $(this._$scroller).scrollTop(top)
      }
    }
  }

  _keyEvent(e) {
    if (e.keyCode === 40) {
      // DOWN
      const $active = $(this._$scroller).find('li.active')
      const $next = $active.length === 0 ? $(this._$scroller).find('li:eq(0)') : $active.next()
      this._tryActive($active, $next)
    } else if (e.keyCode === 38) {
      // UP
      const $active = $(this._$scroller).find('li.active')
      const $prev = $active.length === 0 ? null : $active.prev()
      this._tryActive($active, $prev)
    } else if (e.keyCode === 13) {
      // ENTER
      e.preventDefault()
      const $active = $(this._$scroller).find('li.active')
      if ($active.length === 1) {
        $active.trigger('click')
        $stopEvent(e)
      }
    } else if (e.keyCode === 27) {
      // ESC
      e.preventDefault()
      this.toggle() // hide
      // Auto focus for textarea
      this.props.targetInput && this.props.targetInput.focus()
    }
  }

  search(e) {
    this.setState({ query: e.target.value }, () => {
      $setTimeout(() => this.switchTab(), 300, 'us-search-items')
    })
  }

  clickItem(e, isRemove) {
    const $target = $(e.currentTarget)
    const id = $target.data('id') || $target.parents('.select2-results__option').data('id')

    let exists = false
    let ns = []
    // 单选
    if (this.props.multiple !== false || isRemove) {
      ns = this.state.selected.filter((x) => {
        if (x.id === id) {
          exists = true
          return false
        }
        return true
      })
    }

    let text = $target.text()
    text = text.replace($target.find('em').text(), '').trim() // fix:4.3.4
    const selected = { id: id, text: text }

    if (!exists) ns.push(selected)
    if (ns.length >= 20) {
      RbHighbar.create($L('最多选择 20 项'))
      return false
    }

    this.setState({ selected: ns }, () => {
      typeof this.props.onSelectItem === 'function' && this.props.onSelectItem(selected, isRemove)
    })
  }

  removeItem(e) {
    this.clickItem(e, true)
  }

  containsItem(id) {
    return !!this.state.selected.find((x) => x.id === id)
  }

  getSelected() {
    const ids = []
    this.state.selected.forEach((item) => ids.push(item.id))
    return ids
  }

  val() {
    // v3.7 set
    if (arguments[0]) {
      this._renderValue(arguments[0])
      return
    }
    return this.getSelected()
  }

  toggle() {
    // $(this._$dropdownParent).dropdown('toggle')
    $(this._$dropdownParent).find('[data-toggle="dropdown"]').dropdown('toggle')
  }
}

// ~~ 用户显示
const UserShow = function (props) {
  const viewUrl = props.id && props.noLink !== true ? `#!/View/User/${props.id}` : null
  const avatarUrl = `${rb.baseUrl}/account/user-avatar/${props.id}`

  return (
    <a href={viewUrl} className="user-show" title={props.name} onClick={props.onClick}>
      <div className={`avatar ${props.showName === true ? ' float-left' : ''}`}>{props.icon ? <i className={props.icon} /> : <img src={avatarUrl} alt="Avatar" />}</div>
      {props.showName && (
        <div className={`text-truncate name ${props.deptName ? 'vm' : ''}`}>
          {props.name}
          {props.deptName && <em>{props.deptName}</em>}
        </div>
      )}
    </a>
  )
}

// ~~ 日期显示
class DateShow extends React.Component {
  constructor(props) {
    super(props)
    this.state = {}
  }

  render() {
    const date = this.props.date
    return date ? (
      <span title={this.props.title || date} onClick={() => this.setState({ _showOrigin: !this.state._showOrigin })}>
        {this.props.showOrigin !== false && this.state._showOrigin ? date : $fromNow(date)}
      </span>
    ) : null
  }
}

// ~~ 附件显示
class FileShow extends React.Component {
  render() {
    const file = this.props.file
    const fileName = $fileCutName(file)
    const isImage = $isImage(fileName)
    let imageUrl
    if (isImage) {
      if (file.startsWith('http://') || file.startsWith('https://')) imageUrl = file
      else imageUrl = `${rb.baseUrl}/filex/img/${file}?imageView2/2/w/200/interlace/1/q/100`
    }

    return (
      <div data-key={file} className="img-thumbnail" title={fileName} onClick={() => RbPreview.create(file)}>
        <i className={`file-icon ${isImage && 'image'}`} data-type={$fileExtName(fileName)}>
          {isImage && <img src={imageUrl} />}
        </i>
        <span>{fileName}</span>
        {this.props.removeHandle && (
          <b
            title={$L('移除')}
            onClick={(e) => {
              $stopEvent(e, true)
              this.props.removeHandle(e, file)
            }}>
            <span className="zmdi zmdi-close" />
          </b>
        )}
      </div>
    )
  }
}

// ~~ 引用字段搜索
window.referenceSearch__call = function (selected) {}
window.referenceSearch__dlg
window.referenceSearch__form // fix:4.1.2 哪个表单打开的
// see `reference-search.html`
class ReferenceSearcher extends RbModal {
  renderContent() {
    return this.state.destroy === true ? null : super.renderContent()
  }

  componentDidMount() {
    super.componentDidMount()
    window.referenceSearch__dlg = this
  }

  destroy() {
    this.setState({ destroy: true })
    window.referenceSearch__dlg = null
  }
}

// ~~ 记录选择器
// @see rb-page.js#$initReferenceSelect2
class RecordSelector extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  render() {
    return (
      <div className="input-group has-append">
        <select className="form-control form-control-sm" ref={(c) => (this._$select = c)} multiple={this.props.allowMultiple} />
        <div className="input-group-append">
          <button className="btn btn-secondary" type="button" onClick={() => this._showSearcher()} ref={(c) => (this._$btn = c)}>
            <i className="icon zmdi zmdi-search" />
          </button>
        </div>
      </div>
    )
  }

  componentDidMount() {
    this._initSelect2(false, () => {
      const iv = this.props.initValue || this.props.defaultValue
      if (iv) {
        if (typeof iv === 'object') this.setValue(iv.id, iv.text)
        else this.setValue(iv)
      }
    })
  }

  _initSelect2(reset, cb) {
    let props = this.state
    if (!props.entity) props = { ...(this.props.initValue || this.props.defaultValue) }
    if (!props.entity) return

    if (reset) {
      this.reset()
      this.__select2 && this.__select2.select2('destroy')
      this._ReferenceSearcher && this._ReferenceSearcher.destroy()
      this._ReferenceSearcher = null
    }

    // fix:4.4.10 有字段名时使用 reference 搜索以应用附加过滤条件
    const useRefSearch = props.fieldName && props.fieldEntity
    this.__select2 = $initReferenceSelect2(this._$select, {
      searchType: useRefSearch ? 'reference' : 'search',
      name: props.fieldName,
      entity: useRefSearch ? props.fieldEntity : props.entity,
      placeholder: props.placeholder || props.entityLabel || undefined,
    }).on('change', (e) => {
      typeof props.onSelect === 'function' && props.onSelect(e.target.value)
    })

    cb && cb()
  }

  _showSearcher() {
    const that = this
    window.referenceSearch__call = function (selected) {
      if (that.props.allowMultiple !== true) selected = selected[0]
      that._setValue(selected)
      that._ReferenceSearcher.hide()
    }

    if (this._ReferenceSearcher) {
      this._ReferenceSearcher.show()
    } else {
      const props = this.state // use state
      // fix:4.4.10 有字段名时使用 reference 搜索以应用附加过滤条件
      const hasField = props.fieldName && props.fieldEntity
      const fieldParam = hasField ? `${props.fieldName}.${props.fieldEntity}` : props.entity
      let searchUrl = `${rb.baseUrl}/app/entity/reference-search?field=${fieldParam}`
      if (hasField) searchUrl += `&referenceDataFilter=${$random()}`

      renderRbcomp(<ReferenceSearcher url={searchUrl} title={$L('选择%s', props.entityLabel || '')} useWhite />, function () {
        that._ReferenceSearcher = this
      })
    }
  }

  _setValue(ids) {
    ids = typeof ids === 'string' ? [ids] : ids
    $.get(`/commons/search/read-labels?ids=${$encode(ids.join(','))}`, (res) => {
      const _data = res.data || {}
      for (let id in _data) {
        let currentVal = this.__select2.val()
        if (currentVal && currentVal.includes(id)) {
          // 已有
        } else {
          const o = new Option(_data[id], id, true, true)
          this.__select2.append(o)
        }
      }
      this.__select2.trigger('change')
    })
  }

  // return `id`
  val() {
    return $(this._$select).val()
  }

  // return `{ id:xx, text:xx }`
  getValue() {
    const id = this.val()
    if (id) {
      return {
        id: id,
        text: this.__select2.select2('data')[0].text,
      }
    }
    return null
  }

  setValue(id, text) {
    if (text) {
      const o = new Option(text, id, true, true)
      this.__select2.append(o).trigger('change')
    } else {
      this._setValue(id)
    }
  }

  reset() {
    $(this._$select).val(null).trigger('change')
  }

  componentWillUnmount() {
    this.__select2 && this.__select2.select2('destroy')
  }
}

// ~~ 任意记录选择器
class AnyRecordSelector extends RecordSelector {
  render() {
    return (
      <div className="row">
        <div className="col-4 pr-0">
          <select className="form-control form-control-sm" ref={(c) => (this._$entity = c)}>
            {(this.state.entities || []).map((item) => {
              if ($isSysMask(item.label)) return null
              return (
                <option key={item.name} value={item.name}>
                  {item.label}
                </option>
              )
            })}
          </select>
        </div>
        <div className="col-8 pl-2">{super.render()}</div>
      </div>
    )
  }

  componentDidMount() {
    super.componentDidMount()

    let url = `/commons/metadata/entities?detail=${this.props.allowDetail !== false ? true : false}&bizz=${this.props.allowBizz || false}`
    if (this.props.onlyApproval) url += '&approval=true'
    $.get(url, (res) => {
      let entities = res.data || []
      if (this.props.allowEntities && this.props.allowEntities.length > 0) {
        entities = entities.filter((item) => this.props.allowEntities.includes(item.name))
      }

      this.setState({ entities }, () => {
        this.__select2Entity = $(this._$entity)
          .select2({
            placeholder: $L('无可用'),
            allowClear: false,
            templateResult: function (res) {
              const $span = $('<span class="icon-append"></span>').attr('title', res.text).text(res.text)
              const icon = entities.find((x) => x.entity === res.id)
              $(`<i class="icon zmdi zmdi-${icon ? icon.icon : 'texture'}"></i>`).appendTo($span)
              return $span
            },
          })
          .on('change', (e) => {
            if (e.target.value) {
              this.setState(
                {
                  entity: e.target.value,
                  entityLabel: this.props.entityLabel || this.__select2Entity.select2('data')[0].text,
                },
                () => {
                  if (this._stopEvent) return // for `setValue`
                  this._initSelect2(true)
                },
              )
            }
          })
        // init
        entities[0] && $(this._$entity).val(entities[0].name).trigger('change')

        const iv = this.props.initValue || this.props.defaultValue
        if (iv) {
          if (typeof iv === 'object') this.setValue(iv.id, iv.text)
          else this.setValue(iv)
        }
      })
    })
  }

  getValue() {
    let v = super.getValue()
    if (v) {
      v = { ...v, entity: $(this._$entity).val() }
    }
    return v
  }

  setValue(id, text) {
    super.setValue(id, text)

    const that = this
    function _FN() {
      let idCode = id.substring(0, 3)
      let e = that.state.entities ? that.state.entities.find((x) => x.entityCode + '' === idCode) : null
      if (e) {
        that._stopEvent = true
        $(that._$entity).val(e.name).trigger('change')
        setTimeout(() => (that._stopEvent = false), 20)
      }
    }
    if (this.__select2Entity) _FN()
    else setTimeout(_FN, 200)
  }

  componentWillUnmount() {
    super.componentWillUnmount()
    this.__select2Entity && this.__select2Entity.select2('destroy')
  }
}

// ~~ 通用下拉选择器（select2）
class Select2 extends React.Component {
  render() {
    const props = this.props
    return (
      <select className={props.className || 'form-control form-control-sm'} multiple={props.multiple} disabled={props.disabled} defaultValue={props.defaultValue} ref={(c) => (this._$select = c)}>
        {props.children}
      </select>
    )
  }

  componentDidMount() {
    this.__select2 = $(this._$select).select2(this._select2Options())
    $(this._$select).on('change.rbselect', this._handleChange)
    this.__optionsSig = this._optionsSignature()
  }

  componentDidUpdate() {
    const sig = this._optionsSignature()
    if (sig === this.__optionsSig) return
    // 选项变更后重建 select2 并恢复选中值
    const val = this.val()
    const $el = $(this._$select)
    if ($el.data('select2')) $el.select2('destroy')
    this.__select2 = $el.select2(this._select2Options())
    this.__optionsSig = sig
    if (val != null && val !== '') this.val(val)
  }

  _select2Options() {
    const options = { placeholder: this.props.placeholder, allowClear: this.props.allowClear }
    if (this.props.select2Options) $.extend(options, this.props.select2Options)
    Object.keys(options).forEach((k) => {
      if (options[k] === undefined) delete options[k]
    })
    return options
  }

  _optionsSignature() {
    return $(this._$select)
      .find('option')
      .map((i, el) => `${el.value}|${el.textContent}`)
      .get()
      .join(',')
  }

  componentWillUnmount() {
    if (!this._$select) return
    const $el = $(this._$select)
    $el.off('.rbselect')
    if ($el.data('select2')) $el.select2('destroy')
    this.__select2 = null
    this._$select = null
  }

  _handleChange = () => {
    typeof this.props.onChange === 'function' && this.props.onChange(this.val())
  }

  val(value) {
    if (!this._$select) return null
    const $el = $(this._$select)
    if (value === undefined) return $el.val()
    $el.val(value).trigger('change.select2')
    return this
  }

  select2() {
    return this.__select2
  }
}

// ~~ 选择记录
class RecordSelectorModal extends RbAlert {
  renderContent() {
    return (
      <div className="form ml-3 mr-3">
        <div className="form-group">
          <label className="text-bold">{this.props.title || $L('选择记录')}</label>
          <AnyRecordSelector ref={(c) => (this._AnyRecordSelector = c)} allowEntities={this.props.allowEntities} allowBizz={this.props.allowBizz} allowMultiple={this.props.allowMultiple} />
        </div>
        <div className="form-group mb-2">
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => {
              typeof this.props.onConfirm === 'function' && this.props.onConfirm(this._AnyRecordSelector.val())
              this.hide()
            }}>
            {$L('确定')}
          </button>
        </div>
      </div>
    )
  }

  // -- Usage

  /**
   * @param {*} props
   */
  static create(props) {
    renderRbcomp(<RecordSelectorModal {...props} />)
  }
}

// ~~ 默认 EasyMDE 工具栏
const DEFAULT_MDE_TOOLBAR = (rest) => {
  return [
    {
      name: 'bold',
      action: EasyMDE.toggleBold,
      className: 'mdi mdi-format-bold',
      title: $L('粗体'),
    },
    {
      name: 'italic',
      action: EasyMDE.toggleItalic,
      className: 'mdi mdi-format-italic',
      title: $L('斜体'),
    },
    {
      name: 'strikethrough',
      action: EasyMDE.toggleStrikethrough,
      className: 'mdi mdi-format-strikethrough',
      title: $L('删除线'),
    },
    {
      name: 'heading',
      action: EasyMDE.toggleHeadingSmaller,
      className: 'mdi mdi-format-size',
      title: $L('标题'),
    },
    {
      name: 'unordered-list',
      action: EasyMDE.toggleUnorderedList,
      className: 'mdi mdi-format-list-bulleted',
      title: $L('列表'),
    },
    {
      name: 'ordered-list',
      action: EasyMDE.toggleOrderedList,
      className: 'mdi mdi-format-list-numbered',
      title: $L('数字列表'),
    },
    {
      name: 'link',
      action: EasyMDE.drawLink,
      className: 'mdi mdi-link',
      title: $L('链接'),
    },
    {
      name: 'image',
      action: () => rest && rest._fieldValue__upload && rest._fieldValue__upload.click(),
      className: 'mdi mdi-image',
      title: $L('图片'),
    },
    {
      name: 'table',
      action: EasyMDE.drawTable,
      className: 'mdi mdi-border-all',
      title: $L('表格'),
    },
    {
      name: 'preview',
      action: EasyMDE.togglePreview,
      className: 'mdi mdi-eye no-disable',
      title: $L('预览'),
    },
    // {
    //   name: 'fullscreen',
    //   action: EasyMDE.toggleFullScreen,
    //   className: 'mdi mdi-fullscreen no-disable',
    //   title: $L('全屏'),
    // },
    '|',
    {
      name: 'guide',
      action: () => window.open('https://getrebuild.com/docs/markdown-guide'),
      className: 'mdi mdi-help',
      title: $L('编辑器帮助'),
    },
  ]
}

// ~~ HTML 内容
const WrapHtml = (htmlContent, br) => {
  if (br) htmlContent = htmlContent.replaceAll('\n', '<br/>')
  return <span dangerouslySetInnerHTML={{ __html: htmlContent }} />
}

// ~~ MD > HTML
class Md2Html extends React.Component {
  constructor(props) {
    super(props)
    this.state = {}
  }

  render() {
    return <span ref={(c) => (this._$md2html = c)} dangerouslySetInnerHTML={{ __html: this.state.md2html }} />
  }

  componentDidMount() {
    let md = this.props.markdown
    // 保持 HTML
    if (this.props.keepHtml === false) {
      md = md.replace(/>/g, '&gt;').replace(/</g, '&lt;')
      md = md.replace(/&gt; /g, '> ')
    }

    const that = this
    let cHtml = marked.parse(md, { gfm: true, breaks: true })
    cHtml = cHtml.replace(/<img src="([^"]+)"/g, function (s, src) {
      let srcNew = src + (src.includes('?') ? '&' : '?') + 'imageView2/2/w/1000/interlace/1/q/100'
      // fix:v4.4 分享查看
      if (that.props.csrfToken && srcNew.includes('/filex/img/')) srcNew += `&_csrfToken=${that.props.csrfToken}`
      return s.replace(src, srcNew)
    })

    this.setState({ md2html: cHtml }, () => {
      // 链接安全
      $(this._$md2html)
        .find('a')
        .each(function () {
          const $a = $(this)
          const href = $a.attr('href') || ''
          if (href && !href.startsWith('#') && !/^[a-z][a-z0-9+.-]*:/i.test(href)) {
            $a.attr('target', '_blank').on('click', (e) => {
              $stopEvent(e, false)
            })
          }
          if (!/^https?:\/\//i.test(href)) return
          $a.attr({
            href: `${rb.baseUrl}/commons/url-safe?url=${encodeURIComponent(href)}`,
            target: '_blank',
          }).on('click', (e) => {
            $stopEvent(e, false)
          })
        })

      // 图片预览
      let imgs = []
      $(this._$md2html)
        .find('img[src]')
        .each(function () {
          const $img = $(this)
          let srcNew = $img.attr('src')
          if (srcNew) {
            if (srcNew.includes('/filex/img/')) {
              srcNew = srcNew.split('/filex/img/')[1].split(/[?&]imageView2/)[0]
              if (that.props.csrfToken) srcNew += (srcNew.includes('?') ? '&' : '?') + `&_csrfToken=${that.props.csrfToken}`
            }
            imgs.push(srcNew)
            $img.on('click', (e) => {
              $stopEvent(e, true)
              RbPreview.create(imgs, imgs.indexOf(srcNew) || 0)
            })
          }
        })

      $renderMermaid($(this._$md2html))
    })
  }
}

// ~~ short React.Fragment
const RF = ({ children }) => <React.Fragment>{children}</React.Fragment>

// ~~ 右下弹出框
class RbGritter extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  render() {
    return (
      <div id="gritter-notice-wrapper" className="gritter-main-wrapper">
        {(this.state.items || []).map((item) => {
          const type = item.type || 'success'
          const loading = type === 'loading'
          const icon = item.icon || (type === 'success' ? 'check' : type === 'danger' ? 'close-circle-o' : 'info-outline')
          return (
            <div key={item.itemid} id={item.itemid} className={`gritter-item-wrapper color ${type} animated faster fadeInRight`}>
              <div className="gritter-item">
                <div className="gritter-img-container">
                  <span className="gritter-image">{loading && !item.icon ? <span className="spinner-border text-white" role="status" /> : <i className={`icon zmdi zmdi-${icon}`} />}</span>
                </div>
                <div className="gritter-content gritter-with-image">
                  <a
                    className="gritter-close"
                    onClick={(e) => {
                      $stopEvent(e, true)
                      this._removeItem(item.itemid)
                      typeof item.option.onCancel === 'function' && item.option.onCancel()
                    }}
                    title={$L('关闭')}
                  />
                  {item.option.title && <span className="gritter-title">{item.option.title}</span>}
                  <p>{item.message}</p>
                </div>
              </div>
            </div>
          )
        })}
      </div>
    )
  }

  _addItem(message, option) {
    const rawId = option.id || $random()
    const itemid = `gritter-item-${rawId}`
    const type = option.type || 'success'
    const loading = type === 'loading'

    const item = { itemid: itemid, message: message, type: type, icon: option.icon, option: option }
    this.setState(
      (state) => ({ items: [...(state.items || []), item] }),
      () => {
        const timeout = option.timeout === undefined ? (loading ? 0 : 6000) : option.timeout
        if (timeout > 0) setTimeout(() => this._removeItem(itemid), timeout)
      },
    )
    return rawId
  }

  _updateItem(rawId, message, icon) {
    const itemid = 'gritter-item-' + rawId
    if (!(this.state.items || []).some((item) => item.itemid === itemid)) return
    this.setState((state) => ({
      items: (state.items || []).map((item) => {
        if (item.itemid !== itemid) return item
        const next = { ...item }
        if (message !== undefined) next.message = message
        if (icon !== undefined) next.icon = icon
        return next
      }),
    }))
  }

  _removeItem(itemid) {
    if (!(this.state.items || []).some((item) => item.itemid === itemid)) return
    this.setState((state) => ({ items: (state.items || []).filter((item) => item.itemid !== itemid) }))
  }

  // -- Usage
  /**
   * @param {*} message
   * @param {*} option
   */
  static create(message, option = {}) {
    if (window.top !== window.self && parent.RbGritter) {
      return parent.RbGritter.create(message, option)
    }

    option = { ...option, id: option.id || $random() }
    if (this._RbGritter) {
      this._RbGritter._addItem(message, option)
    } else {
      const that = this
      renderRbcomp(<RbGritter />, function () {
        that._RbGritter = this
        that._RbGritter._addItem(message, option)
      })
    }
    return option.id
  }

  /**
   * @param {string} id
   * @param {string} message
   * @param {string} icon
   */
  static update(id, message, icon) {
    if (!id) return
    if (window.top !== window.self && parent.RbGritter) {
      parent.RbGritter.update(id, message, icon)
    } else if (this._RbGritter) {
      this._RbGritter._updateItem(id, message, icon)
    }
  }

  /**
   * @param {*} id
   */
  static remove(id) {
    if (!id) return
    if (window.top !== window.self && parent.RbGritter) {
      parent.RbGritter.remove(id)
    } else if (this._RbGritter) {
      this._RbGritter._removeItem('gritter-item-' + id)
    }
  }
}

// ~~ 代码查看
class CodeViewport extends React.Component {
  render() {
    return (
      <div className="code-viewport">
        <pre ref={(c) => (this._$code = c)}>LOADING</pre>
        <a
          className="copy"
          title={$L('复制')}
          onClick={(e) => {
            if (typeof this.props.onCopy === 'function') this.props.onCopy(e, $(this._$code).text())
            else $clipboard2(e.currentTarget, $(this._$code).text())
          }}>
          <i className="icon mdi mdi-content-copy" />
        </a>
      </div>
    )
  }

  componentDidMount() {
    this._$code.textContent = $formatCode(this.props.code || '', this.props.type)
  }

  UNSAFE_componentWillReceiveProps(newProps) {
    // eslint-disable-next-line eqeqeq
    if (newProps.code && newProps.code != this.props.code) {
      this._$code.textContent = $formatCode(newProps.code, this.props.type)
    }
  }
}

// ~~ 代码编辑器
class CodeEditor extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
    this._isCode = true // 是否使用 CodeMirror
  }

  render() {
    return (
      <div className={`code-editor ${this.props.readonly && 'cm-readonly'} ${this.props.heightAuto && 'cm-auto-height'}`} ref={(c) => (this._$element = c)}>
        <textarea
          className="form-control formula-code"
          data-fix-autosize-height={this.props.heightAuto ? '37px' : null}
          spellCheck="false"
          defaultValue={this.props.value || ''}
          ref={(c) => (this._$content = c)}
          onChange={(e) => {
            if (!window.CodeMirror) {
              let cc = e.target.value
              console.log('Code change:', cc)
              typeof this.props.onChange === 'function' && this.props.onChange(cc)
            }
          }}
          readOnly={this.props.readonly === true}
        />
        {this.renderActions()}
      </div>
    )
  }

  renderActions() {
    return (
      <div className={`code-editor-actions ${this.props.isCode === false ? 'light' : ''}`}>
        {!this.props.readonly && (
          <a title={$L('格式化')} onClick={() => this.formatCode()}>
            <i className="icon mdi mdi-wrap" />
          </a>
        )}
        <a title={$L('全屏')} onClick={() => this.fullscreen()} className="hide">
          <i className="icon mdi mdi-fullscreen" />
        </a>
        {this.props.extraActions &&
          this.props.extraActions.map((a, idx) => {
            return (
              <a onClick={() => a.onClick(this)} title={a.name} key={idx}>
                <i className={`icon mdi mdi-${a.icon}`} />
              </a>
            )
          })}
      </div>
    )
  }

  componentDidMount() {
    if (this._isCode && window.CodeMirror) {
      this._initTimer = setTimeout(() => {
        this._initTimer = null
        if (this._$content) this.initCodeMirror()
      }, 200)
    } else if (this.props.heightAuto) {
      autosize(this._$content)
    }

    this.props.autoFocus === true && setTimeout(() => this.focus(), 220)
  }

  initCodeMirror() {
    this.destroy()

    let options = {
      mode: 'text/jsx',
      theme: 'material',
      lineNumbers: true,
      dragDrop: false,
      smartIndent: true,
      styleActiveLine: true,
      autoCloseBrackets: true,
      matchBrackets: !this.props.readonly,
      lint: {
        esversion: 6,
      },
      hintOptions: {
        completeSingle: false,
        useGlobalScope: false,
      },
      readOnly: this.props.readonly === true,
      viewportMargin: Infinity,
      lineWrapping: true,
      ...this.props.cmOptions,
    }

    const cm5 = window.CodeMirror.fromTextArea(this._$content, options)
    cm5.on('change', (instance) => {
      // let se = instance.getScrollerElement()
      // instance.setSize(null, se.scrollHeight)

      let cc = instance.getValue()
      typeof this.props.onChange === 'function' && this.props.onChange(cc)
    })

    this._CodeMirror = cm5

    // 自动高度
    if (this.props.heightAuto) {
      $(cm5.getWrapperElement())
        .find('.CodeMirror-scroll')
        .each(function () {
          this.style.setProperty('min-height', '37px', 'important')
        })
    }
  }

  componentWillUnmount() {
    this.destroy()
  }

  destroy() {
    if (this._initTimer) {
      clearTimeout(this._initTimer)
      this._initTimer = null
    }
    if (this._CodeMirror) {
      this._CodeMirror.toTextArea()
      this._CodeMirror = null
    } else if (this.props.heightAuto) {
      autosize.destroy(this._$content)
    }
  }

  val() {
    if (arguments.length) {
      if (this._CodeMirror) {
        this._CodeMirror.setValue(arguments[0])
      } else {
        this._$content.value = arguments[0]
        if (this.props.heightAuto) autosize.update(this._$content)
      }
    } else {
      if (this._CodeMirror) return this._CodeMirror.getValue()
      else return this._$content.value
    }
  }

  focus() {
    if (this._CodeMirror) this._CodeMirror.focus()
    else if (this._$content) this._$content.focus()
  }

  insertAtCursor(text) {
    if (this._CodeMirror) this._CodeMirror.replaceSelection(text)
    else if (this._$content) $(this._$content).insertAtCursor(text)
  }

  formatCode() {
    let cc = this.val()
    cc = typeof this.props.formatter === 'function' ? this.props.formatter(cc) : $formatCode(cc)

    if (this._CodeMirror) {
      const cm = this._CodeMirror
      cm.replaceRange(cc, { line: 0, ch: 0 }, cm.posFromIndex(cm.getValue().length))
    } else {
      this.val(cc)
    }
  }

  fullscreen() {
    let $s = $('.modal-wrapper>.modal.show')
    let $e = $(this._$element)
    let $cm = $e.find('.CodeMirror')
    let is = this._fullscreen === 1

    if (is) {
      $s.scrollTop(this._fullscreen_scrollTop)
      $('html').removeClass('mde-fullscreen')
      $e.removeClass('code-editor-fullscreen')
      // $cm.height(300)

      this._fullscreen = 0
    } else {
      this._fullscreen_scrollTop = $s.scrollTop()
      $s.scrollTop(0)
      $('html').addClass('mde-fullscreen')
      $e.addClass('code-editor-fullscreen')
      $cm.height($(window).height())

      this._fullscreen = 1
    }
  }
}

// ~~ 提示词/指令编辑器（基于 EasyMDE，支持插入字段变量与工具）
class PromptEditor extends React.Component {
  constructor(props) {
    super(props)
    this.state = { tools: [], fields: [] }
    this._$menus = {}
    this._psMenus = {}
    this._fullscreen = false
  }

  render() {
    const fields = this.state.fields
    const tools = this.state.tools

    return (
      <div className="rb-prompt-editor" ref={(c) => (this._$element = c)}>
        <textarea ref={(c) => (this._$content = c)} defaultValue={this.props.value || ''} placeholder={this.props.placeholder || ''} />
        <div className="code-editor-actions btm light">
          {fields.length > 0 && this._renderFieldMenu(fields)}
          {tools.length > 0 && this._renderToolMenu(tools)}
          <a title={$L('全屏')} ref={(c) => (this._$fullscreenBtn = c)} onClick={() => this._toggleFullscreen()}>
            <i className="mdi mdi-fullscreen" />
          </a>
        </div>
      </div>
    )
  }

  _renderInsMenu(key, title, icon, content) {
    return (
      <span className="dropdown dropup" key={key}>
        <a title={title} data-toggle="dropdown" aria-haspopup="true" aria-expanded="false" onClick={() => this._onOpenInsMenu(key)}>
          <i className={`mdi ${icon}`} />
        </a>
        <div className="dropdown-menu auto-scroller dropdown-menu-right" ref={(c) => (this._$menus[key] = c)}>
          {content}
        </div>
      </span>
    )
  }

  _renderFieldMenu(fields) {
    const asName = !!this.props.fieldAsName
    const content = fields.map((f) => {
      let typeMark = 'T'
      if (['DATE', 'DATETIME', 'TIME'].includes(f.type)) typeMark = 'D'
      else if (['NUMBER', 'DECIMAL'].includes(f.type)) typeMark = 'N'
      return (
        <a key={f.name} className="dropdown-item" data-name={f.name} data-pinyin={f.quickCode} onClick={() => this._insert(asName ? f.name : `{${f.name}}`)}>
          <em>{typeMark}</em>
          {f.label || f.name}
        </a>
      )
    })
    return this._renderInsMenu('field', asName ? $L('插入字段') : $L('插入字段变量'), 'mdi-code-braces down-1', content)
  }

  _renderToolMenu(tools) {
    const groups = []
    tools.forEach((t) => {
      const title = t.groupTitle || ''
      let g = groups.find((x) => x.title === title)
      if (!g) {
        g = { title, items: [] }
        groups.push(g)
      }
      g.items.push(t)
    })

    const content = groups.map((g) => (
      <RF key={g.title}>
        {g.title && <div className="dropdown-item-text">{g.title}</div>}
        {g.items.map((t) => {
          const desc = t.userDescription || t.description || ''
          return (
            <a key={t.name} className="dropdown-item" data-name={t.name} title={desc} onClick={() => this._insert(t.name)}>
              {t.name}
            </a>
          )
        })}
      </RF>
    ))
    return this._renderInsMenu('tool', $L('插入 Rex AI 工具'), 'mdi-wrench-outline fs-16', content)
  }

  componentDidMount() {
    const mde = new EasyMDE({
      element: this._$content,
      status: false,
      autoDownloadFontAwesome: false,
      spellChecker: false,
      toolbar: false,
      placeholder: this.props.placeholder || '',
      codeMirrorOptions: {
        viewportMargin: Infinity,
      },
    })
    this._mde = mde
    mde.codemirror.on('change', () => {
      typeof this.props.onChange === 'function' && this.props.onChange(mde.value())
    })
    this._initMenuSearch('field')
    this._loadFields()

    $.get('/admin/integration/aibot/tool-list', (res) => {
      if (this._unmounted) return
      const hidden = window.TOOL_HIDES || []
      const groupOf = window.toolGroupOf
      const groups = window.TOOL_GROUPS || []
      const orderOf = window.toolOrderOf
      const tools = ((res && res.data) || [])
        .filter((t) => !t.disabled && !hidden.includes(t.name))
        .map((t) => {
          const group = groupOf ? groupOf(t.name, t) : 'action'
          const groupItem = groups.find((g) => g.key === group)
          return { ...t, group: group, groupTitle: groupItem ? groupItem.title : '' }
        })
        .sort((a, b) => {
          const ga = groupOf ? groupOf(a.name, a) : 'action'
          const gb = groupOf ? groupOf(b.name, b) : 'action'
          const ia = groups.findIndex((g) => g.key === ga)
          const ib = groups.findIndex((g) => g.key === gb)
          return ia - ib || (orderOf ? orderOf(a.name, ga) - orderOf(b.name, gb) : 0) || a.name.localeCompare(b.name)
        })
      this.setState({ tools }, () => this._initMenuSearch('tool'))
    })
  }

  componentDidUpdate(prevProps) {
    if (!this._mde) return
    if (this.props.entity !== prevProps.entity || this.props.fieldsDeep !== prevProps.fieldsDeep) this._loadFields()
    this._initMenuSearch('field')
    this._initMenuSearch('tool')
    const val = this.props.value || ''
    if (this.props.value !== prevProps.value && this._mde.value() !== val) {
      this._mde.value(val)
    }
  }

  _loadFields() {
    const entity = this.props.entity
    const deep = this.props.fieldsDeep === undefined ? 3 : this.props.fieldsDeep
    const key = entity ? `${entity}:${deep}` : ''
    this._fieldsKey = key
    if (!entity) {
      this.setState({ fields: [] })
      return
    }
    $.get(`/commons/metadata/fields?entity=${encodeURIComponent(entity)}&deep=${deep}`, (res) => {
      if (this._unmounted || this._fieldsKey !== key) return
      this.setState({ fields: (res && res.data) || [] })
    })
  }

  componentWillUnmount() {
    this._unmounted = true
    $(document).off('keydown.rbPromptEditorFullscreen')
    if (this._fullscreen) $('html').removeClass('mde-fullscreen')
    Object.keys(this._$menus).forEach((key) => {
      if (this._psMenus[key] && this._$menus[key]) {
        $(this._$menus[key]).perfectScrollbar('destroy')
        this._psMenus[key] = false
      }
    })
    if (this._mde) {
      this._mde.toTextArea()
      this._mde = null
    }
  }

  _initMenuSearch(key) {
    const el = this._$menus[key]
    if (!el || el.querySelector('.searchbox')) return
    const $el = $(el)
    $dropdownMenuSearch($el)
    $el.on('input', () => {
      setTimeout(() => {
        $el.find('.dropdown-header, .dropdown-item-text').each(function () {
          let $next = $(this).next()
          let visible = false
          while ($next.length && !$next.hasClass('dropdown-header') && !$next.hasClass('dropdown-item-text')) {
            if ($next.hasClass('dropdown-item') && !$next.hasClass('hide')) {
              visible = true
              break
            }
            $next = $next.next()
          }
          $(this).toggleClass('hide', !visible)
        })
        if (this._psMenus[key] && typeof $el.perfectScrollbar === 'function') $el.perfectScrollbar('update')
      }, 250)
    })
  }

  _onOpenInsMenu(key) {
    setTimeout(() => this._initMenuScroll(key), 50)
  }

  _initMenuScroll(key) {
    const el = this._$menus[key]
    if (!el || typeof $(el).perfectScrollbar !== 'function') return
    if (this._psMenus[key]) $(el).perfectScrollbar('update')
    else {
      $(el).perfectScrollbar()
      this._psMenus[key] = true
    }
  }

  _insert(text) {
    if (!this._mde) return
    const cm = this._mde.codemirror
    const pos = cm.getCursor()
    cm.setSelection(pos, pos)
    cm.replaceSelection(text)
    cm.focus()
  }

  _toggleFullscreen() {
    if (!this._mde) return
    const isFull = !this._fullscreen
    this._fullscreen = isFull
    $('html').toggleClass('mde-fullscreen', isFull)
    $(this._$element).toggleClass('code-editor-fullscreen', isFull)
    $(document).off('keydown.rbPromptEditorFullscreen')
    if (isFull) {
      $(document).on('keydown.rbPromptEditorFullscreen', (e) => {
        if (e.key !== 'Escape' || !this._fullscreen) return
        const $el = $(this._$element)
        if ($el.find('.dropdown-menu.show, .CodeMirror-dialog').length > 0) return
        e.preventDefault()
        this._toggleFullscreen()
      })
    }
    if (this._$fullscreenBtn) {
      $(this._$fullscreenBtn)
        .attr('title', isFull ? $L('退出全屏') : $L('全屏'))
        .find('i')
        .attr('class', isFull ? 'mdi mdi-fullscreen-exit' : 'mdi mdi-fullscreen')
    }
    setTimeout(() => this._mde && this._mde.codemirror.refresh(), 0)
  }
}

// ~~ HTML 编辑器
class HtmlEditor extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  render() {
    return (
      <div className="html-editor">
        <textarea className="form-control" spellCheck="false" defaultValue={this.props.value || ''} ref={(c) => (this._$content = c)} />
        <input type="file" className="hide" accept="image/*" data-noname="true" ref={(c) => (this._$content_image = c)} />
      </div>
    )
  }

  componentDidMount() {
    this.initTnyMCE()
  }

  initTnyMCE() {
    this.destroy()

    let _scrollTop = 0
    window.tinymce.init({
      // selector: undefined,
      target: this._$content,
      license_key: 'gpl',
      language: rb.locale,
      plugins: 'table code image lists pagebreak autoresize fullscreen',
      menubar: 'edit view insert format table',
      toolbar: 'undo redo styles bold italic alignleft aligncenter alignright alignjustify fullscreen',
      highlight_on_focus: false,
      setup: (editor) => {
        this._TinyMCE = editor

        // 上传图片
        $createUploader(this._$content_image, null, (res) => {
          this.image_callback(`${rb.baseUrl}/filex/img/${res.key}`)
        })
        //
        editor.on('NodeChange', () => {
          let cc = editor.getContent()
          typeof this.props.onChange === 'function' && this.props.onChange(cc)
        })
        //
        editor.on('FullscreenStateChanged', (e) => {
          let $s = $('.modal-wrapper>.modal.show')
          if (e.state) {
            _scrollTop = $s.scrollTop()
            $s.scrollTop(0)
          } else {
            $s.scrollTop(_scrollTop)
          }
        })
      },
      file_picker_callback: (callback, value, meta) => {
        if (meta.filetype === 'image') {
          this.image_callback = callback
          this._$content_image.click()
        }
      },
      resize: false,
      font_family_formats: ['黑体', '仿宋', '楷体', '标楷体', '华文仿宋', '华文楷体', '宋体', '微软雅黑', 'Arial', 'Tahoma', 'Verdana', 'Times New Roman', 'Courier New'].join(';'),
      protect: [/<style[^>]*>[\s\S]*?<\/style>/g],
      height: 300,
      width: '100%',
      min_height: 300,
      max_height: 2000,
      autoresize_bottom_margin: 1,
    })
  }

  componentWillUnmount() {
    this.destroy()
  }

  destroy() {
    if (this._TinyMCE) {
      this._TinyMCE.remove()
      this._TinyMCE = null
    }
  }

  val() {
    if (arguments.length) {
      this._TinyMCE.setContent(arguments[0])
    } else {
      return this._TinyMCE.getContent()
    }
  }

  focus() {
    this._TinyMCE.focus()
  }

  insertAtCursor(text) {
    this._TinyMCE.insertContent(text)
  }

  formatCode() {
    let cc = this.val()
    cc = $formatCode(cc, 'html')
    this.val(cc)
  }
}

// ~~ 树组件 v2.5 v3.7
// TODO 子级延迟渲染
class AsideTree extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props, expandItems: [] }
    this.__items = {}
  }

  render() {
    return <div className={`aside-2tree ${this.props.hideCollapse ? 'hide-collapse' : ''}`}>{this.renderTree(this.props.data || [])}</div>
  }

  renderTree(items, item) {
    return (
      <ul className={`list-unstyled m-0 ${item && !this.state.expandItems.contains(item.id) ? 'hide' : ''}`}>
        {items.map((item) => {
          let $children = null
          if (item.children && item.children.length > 0) {
            $children = this.renderTree(item.children, item)
          }
          const $item = this.renderItem(item, $children !== null)
          return (
            <RF key={item.id}>
              {$item}
              {$children}
            </RF>
          )
        })}
      </ul>
    )
  }

  renderItem(item, hasChild) {
    this.__items[item.id] = item
    return (
      <li className={this.state.activeItem === item.id ? 'active' : ''}>
        <span
          className={`collapse-icon ${hasChild ? '' : 'no-child'}`}
          onClick={() => {
            if (hasChild) {
              const expandItemsNew = this.state.expandItems
              expandItemsNew.toggle(item.id)
              this.setState({ expandItems: expandItemsNew })
            }
          }}>
          <i className={`zmdi zmdi-chevron-right ${this.state.expandItems.contains(item.id) ? 'open' : ''} `} />
        </span>
        <a
          data-id={item.id}
          className={`text-ellipsis ${item.disabled ? 'text-disabled' : ''}`}
          title={item.disabled ? $L('已禁用') : null}
          onClick={() => {
            this.setState({ activeItem: item.id }, () => {
              typeof this.props.onItemClick === 'function' && this.props.onItemClick(item)
            })
          }}>
          {this.props.icon && <i className={`icon ${this.props.icon}`} />}
          {item.text || item.name}

          {item.private === true && <i className="icon flag zmdi zmdi-lock" title={$L('私有')} />}
          {!!item.specUsers && <i className="icon flag zmdi zmdi-account" title={$L('指定用户')} />}
        </a>
        {typeof this.props.extrasAction === 'function' && this.props.extrasAction(item)}
      </li>
    )
  }

  refresh(data) {
    this.__items = {}
    this.setState({ data: data })
  }

  triggerClick(id) {
    const item = this.__items[id]
    if (item) {
      this.setState({ activeItem: item.id }, () => {
        typeof this.props.onItemClick === 'function' && this.props.onItemClick(item)

        // 树状需要展开父级
        let ps = []
        let loop = item
        while (loop.parent) {
          ps.push(loop.parent)
          loop = this.__items[loop.parent]
        }
        ps.length > 0 && this.setState({ expandItems: ps })
      })
    }
  }

  // 获取所有子级 ID
  static findAllChildIds(item) {
    function _find(x, into) {
      into.push(x.id)
      if (x.children && x.children.length > 0) {
        x.children.forEach((xx) => _find(xx, into))
      }
    }

    const s = []
    _find(item, s)
    return s
  }
}

// ~~ 文件重命名
class FileRename extends RbAlert {
  constructor(props) {
    super(props)
    this.__fileName = $fileCutName(this.props.fileKey)
  }

  renderContent() {
    const fileExt = $fileExtName(this.__fileName)
    const isOffice = this.props.fileId && ['doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx'].includes(fileExt)
    const isMd = this.props.fileId && ['md'].includes(fileExt)

    return (
      <form className="rbalert-form-sm">
        <div className="form-group">
          <label className="text-dark text-bold">{$L('重命名')}</label>
          <input type="text" className="form-control form-control-sm" defaultValue={this.__fileName} placeholder={this.__fileName} ref={(c) => (this._$fileName = c)} maxLength="100" />
        </div>
        <div className="form-group mb-1">
          <button disabled={this.state.disabled} type="button" className="btn btn-primary" onClick={(e) => this.handleConfirm(e)}>
            {$L('确定')}
          </button>
          {(isOffice || isMd) && (
            <a className="btn btn-link ml-1" href={`${rb.baseUrl}/filex/editor?src=${this.props.fileId}`} target="_blank">
              <i className="mdi mdi-file-document-edit icon" />
              &nbsp;
              {$L('在线编辑')}
            </a>
          )}
        </div>
      </form>
    )
  }

  componentDidMount() {
    super.componentDidMount()
    // 选择
  }

  handleConfirm(e) {
    const newName = $val(this._$fileName)
    if (!newName || this.__fileName === newName) {
      typeof this.props.onConfirm === 'function' && this.props.onConfirm(null) // Nochangs
      this.hide()
      return
    }

    // 统一提交重命名，renameUrl 由调用方按文件类型构造
    if (this.props.renameUrl) {
      this.disabled(true)
      $.post(this.props.renameUrl(newName), (res) => {
        if (res.error_code === 0) {
          this.hide()
          typeof this.props.onRenamed === 'function' && this.props.onRenamed()
        } else {
          RbHighbar.error(res.error_msg)
          this.disabled(false)
        }
      })
      return
    }

    typeof this.props.onConfirm === 'function' && this.props.onConfirm(newName, this)
  }
}

// ~~ 百度地图
// https://mapopen-pub-jsapi.bj.bcebos.com/jsapi/reference/jsapi_webgl_1_0.html#a1b0
class BaiduMap extends React.Component {
  constructor(props) {
    super(props)
    this._mapid = `map-${$random()}`
  }

  render() {
    return <div className="map-container" id={this._mapid} />
  }

  componentDidMount() {
    const that = this
    $useMap(() => {
      const _BMapGL = window.BMapGL
      const map = new _BMapGL.Map(that._mapid)
      map.addControl(new _BMapGL.ZoomControl())
      map.addControl(new _BMapGL.ScaleControl())
      // 滚动缩放
      if (that.props.disableScrollWheelZoom !== true) {
        map.addControl(new _BMapGL.LocationControl())
        map.enableScrollWheelZoom()
      }

      that._map = map

      // 初始位置
      const init = that.props.lnglat
      if (init) {
        if (init.lng && init.lat) {
          that.center(init)
        } else if (init.text) {
          const geoc = new _BMapGL.Geocoder()
          geoc.getPoint(init.text, function (point) {
            that.center(point)
          })
        }
      } else if (this.props.autoPosition !== false) {
        const geol = new _BMapGL.Geolocation()
        geol.enableSDKLocation()
        geol.getCurrentPosition(function (e) {
          if (this.getStatus() === window.BMAP_STATUS_SUCCESS) {
            map.centerAndZoom(e.point, 14)
          } else {
            map.centerAndZoom('北京市', 14)
            console.log('Geolocation failed :', this.getStatus())
          }
        })
      }

      // 点选
      if (that.props.canPin) {
        const geoc = new _BMapGL.Geocoder()
        let lastMarker = null

        map.addEventListener('click', function (e) {
          if (lastMarker) map.removeOverlay(lastMarker)

          const latlng = e.latlng
          lastMarker = new _BMapGL.Marker(new _BMapGL.Point(latlng.lng, latlng.lat))
          map.addOverlay(lastMarker)

          geoc.getLocation(latlng, (r) => {
            const v = {
              lng: latlng.lng,
              lat: latlng.lat,
              text: r.address,
            }
            typeof that.props.onPin === 'function' && that.props.onPin(v)
          })
        })

        // 搜索
        that._mapLocalSearch = new _BMapGL.LocalSearch(map, {
          renderOptions: { map: map },
          onSearchComplete: function (results) {
            that.__lastSearchResults43 = []
            if (results && results.getCurrentNumPois && results.getCurrentNumPois() > 0) {
              for (let i = 0; i < results.getCurrentNumPois(); i++) {
                that.__lastSearchResults43.push(results.getPoi(i))
              }
            }
            typeof that.props.onSearch === 'function' && that.props.onSearch(that.__lastSearchResults43)
          },
        })
      }
    })
  }

  componentWillUnmount() {
    this._map && this._map.destroy()
    this._map = null
  }

  center(lnglat) {
    if (!lnglat.lng || !lnglat.lat) return

    const _BMapGL = window.BMapGL
    const map = this._map

    const point = new _BMapGL.Point(lnglat.lng, lnglat.lat)
    if (map.isLoaded()) {
      map.clearOverlays()
      // map.panTo(point)
      map.flyTo(point, 14)
    } else {
      setTimeout(() => map.centerAndZoom(point, 14), 200)
    }

    map.addOverlay(
      new _BMapGL.Marker(point, {
        title: lnglat.text || lnglat.address || '',
      }),
    )
  }

  search(s) {
    this._mapLocalSearch.search(s)
  }

  getMap() {
    return this._map
  }
}

/**
 * JSX 组件渲染
 *
 * @param {*} JSX
 * @param {*} container id or object of element (or function of callback)
 * @param {*} callback callback on mounted
 * @param {*} v18
 */
const renderRbcomp = function (JSX, container, callback, v18) {
  if (typeof container === 'function') {
    callback = container
    container = null
  }

  container = container || $random('react-container-', true, 32)
  if (typeof container === 'string') {
    const c = document.getElementById(container)
    if (c) {
      container = c
    } else {
      if (container.startsWith('react-container-')) container = $(`<div id="${container}"></div>`).appendTo(document.body)[0]
      else throw 'No element found : ' + container
    }
  } else if (container instanceof $) {
    container = container[0]
  }

  if (v18 && !!ReactDOM.createRoot) {
    const root = ReactDOM.createRoot(container)
    const JSX18 = React.cloneElement(JSX, { __root18: root })
    root.render(JSX18)
    return root
  }

  ReactDOM.render(JSX, container, callback)
  return container
}

// 渲染可重用组件
const __DLGCOMPS = {}
const renderDlgcomp = function (JSX, id) {
  if (__DLGCOMPS[id]) {
    __DLGCOMPS[id].show()
  } else {
    renderRbcomp(JSX, function () {
      __DLGCOMPS[id] = this
    })
  }
}

// for: React v18
const renderRbcomp18 = function (JSX, container) {
  return renderRbcomp(JSX, container, null, true)
}

// destroy select2
function __destroySelect2(__select2) {
  if (__select2) {
    if (Array.isArray(__select2)) {
      __select2.forEach((s) => s.select2('destroy'))
    } else {
      __select2.select2('destroy')
    }
  }
}

// -- 扩展组件

// 文件上传/处理
// props = { operTypes=操作类型, multiple=是否多文件, accept=允许的文件类型, tips=提示信息, taskMode=是否任务模式, onSuccess=成功回调, title=标题, confirmText=确认按钮文字 }
// props.operTypes = [{ name=选项名称, text=选项文本, multiple=是否多文件, accept=允许的文件类型, tips=提示信息 }]
// resules = [[ 'Col1', 'Col2' ], [ 'Col1', { text:'Col2', url:'xxx' } ]]
class FilesHandlerComponent extends RbModalHandler {
  constructor(props) {
    super(props)

    let multiple = props.multiple
    let accept = props.accept
    let tips = props.tips
    this.props.operTypes &&
      this.props.operTypes.forEach((item, idx) => {
        if (idx === 0) {
          multiple = item.multiple
          accept = item.accept
          tips = item.tips
        }
      })
    this.state.multiple = multiple !== false
    this.state.accept = accept || null
    this.state.tips = tips || null
  }

  render() {
    return (
      <RbModal title={this.props.title || $L('上传文件')} ref={(c) => (this._dlg = c)} disposeOnHide>
        {this.state.tips && <RbAlertBox message={this.state.tips} type="warning" />}

        <div className="form">
          {this.props.operTypes && (
            <div className="form-group row pn-1">
              <label className="col-sm-3 col-form-label text-sm-right">{$L('操作类型')}</label>
              <div className="col-sm-7 pt-1" ref={(c) => (this._$operTypes = c)}>
                {this.props.operTypes.map((item, idx) => {
                  let key = item.name || item.key
                  return (
                    <label className="custom-control custom-control-sm custom-radio custom-control-inline mb-2" key={key}>
                      <input
                        className="custom-control-input"
                        name="dataRange"
                        type="radio"
                        value={key}
                        defaultChecked={idx === 0}
                        onClick={() => {
                          if (item.tips) this.setState({ tips: item.tips })
                        }}
                        multiple={this.state.multiple}
                        accept={this.state.accept}
                      />
                      <span className="custom-control-label">{item.text || item.label}</span>
                    </label>
                  )
                })}
              </div>
            </div>
          )}
          <div className="form-group row">
            <label className="col-sm-3 col-form-label text-sm-right">{$L('上传文件')}</label>
            <div className="col-sm-7">
              <div className="file-select" style={{ marginTop: 1 }}>
                <input type="file" className="inputfile" id="FilesHandlerComponent__file" data-local="temp" multiple={this.props.multiple} ref={(c) => (this._$file = c)} />
                <label htmlFor="FilesHandlerComponent__file" className="btn-secondary">
                  <span className="zmdi zmdi-upload" />
                  <span className="ml-1">{$L('上传文件')}</span>
                </label>
              </div>
              <div className="file-field files">
                {this.state.files &&
                  this.state.files.map((file) => {
                    return (
                      <div
                        key={file}
                        className="img-thumbnail"
                        onClick={() => {
                          // RbPreview.create(file)
                        }}>
                        <i className="file-icon" data-type={$fileExtName(file)} />
                        <span>{$fileCutName(file)}</span>
                        <b title={$L('移除')} onClick={(e) => this._removeFile(file, e)}>
                          <span className="zmdi zmdi-close" />
                        </b>
                      </div>
                    )
                  })}
              </div>
            </div>
          </div>
          <div className="form-group row footer">
            <div className="col-sm-7 offset-sm-3" ref={(c) => (this._$btns = c)}>
              <button className="btn btn-primary" type="button" onClick={(e) => this._handleConfirm(e)}>
                {this.props.confirmText || $L('确定')}
              </button>
              <a className="btn btn-link" onClick={this.hide}>
                {$L('取消')}
              </a>
            </div>
          </div>
          {this.renderResults()}
        </div>
      </RbModal>
    )
  }

  // 渲染结果
  renderResults() {
    // 结果集中包括标题（第一行）
    const resultsHead = this.state.resultsHead

    return this.state.results ? (
      <div className="FilesHandlerComponent__results">
        <table className="table table-sm">
          {resultsHead && (
            <thead>
              <tr>
                <th width="50" />
                {this.state.results[0].map((c, idx) => {
                  return <th key={idx}>{c}</th>
                })}
              </tr>
            </thead>
          )}
          <tbody>
            {this.state.results.map((row, idx) => {
              if (resultsHead && idx === 0) return null

              return (
                <tr key={idx}>
                  <td className="text-muted" width="50">
                    {resultsHead ? idx : idx + 1}
                  </td>
                  {row.map((c, idx2) => {
                    let cell = c
                    // 支持 { text, url } 格式的链接
                    if (typeof c === 'object') {
                      cell = (
                        <a target="_blank" href={c.url}>
                          {c.text}
                        </a>
                      )
                    }
                    return <td key={idx2}>{cell}</td>
                  })}
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
    ) : null
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()

    $multipleUploader(this._$file, (res) => {
      let files = this.state.files || []
      // 多文件支持
      if (!this.props.multiple) files = []

      let hasByName = $fileCutName(res.key)
      hasByName = files.find((x) => $fileCutName(x) === hasByName)
      if (!hasByName) {
        files.push(res.key)
        this.setState({ files: files })
      }
    })
  }

  _removeFile(file) {
    let files = this.state.files || []
    files.remove(file)
    this.setState({ files: files })
  }
  _handleConfirm(e) {
    let _post = {
      opType: $(this._$operTypes).find('input:checked').val(),
      files: this.state.files,
    }
    if ((_post.files || []).length === 0) {
      return RbHighbar.createl('请选择文件')
    }

    let $btn = $(this._$btns).find('.btn').button('loading')
    $mp.start()
    $.post('/customized/files-handler', JSON.stringify(_post), (res) => {
      if (res.error_code === 0) {
        if (this.props.taskMode) {
          this._checkTaskState(res.data) // taskid
        } else {
          this._onSuccess(this)
        }
      } else {
        RbAlert.create(res.error_msg || $L('系统繁忙，请稍后重试'), {
          type: 'danger',
        })

        setTimeout(() => {
          $mp.end()
          $btn.button('reset')
        }, 500)
      }
    })
  }

  _onSuccess(_this, taskData) {
    let FN = _this.props.onSuccess
    if (typeof FN !== 'function') {
      FN = function () {
        RbHighbar.success($L('操作成功'))
        _this.hide()
      }
    }
    FN(_this, taskData)
    $mp.end()
  }

  _checkTaskState(taskid) {
    $.get(`/commons/task/state?taskid=${taskid}`, (res) => {
      if (res.data && res.data.isCompleted) {
        this._onSuccess(this, res.data)
      } else {
        setTimeout(() => this._checkTaskState(taskid), 1000)
      }
    })
  }

  reset() {
    this.setState({ files: null, results: null, resultsHead: null })
    $(this._$btns).find('.btn').button('reset')
  }

  // -- 工具方法

  /**
   * 上传文件
   *
   * @param {} onSuccess
   * @param {} props
   */
  static upload(onSuccess, props = { multiple: false, accept: null }) {
    let $file = $('#__FilesHandlerComponent-upload')
    if ($file.length === 0) {
      $file = $('<div id="__FilesHandlerComponent-upload" class="hide"><input type="file" data-local="temp" /></div>').appendTo(document.body)
    }

    $file = $file.find('input')
    $file.attr('multiple', props.multiple === true)
    $file.attr('accept', props.accept || '*/*')

    $multipleUploader($file, (res) => {
      console.log('Uploaded :', res)
      typeof onSuccess === 'function' && onSuccess(res)
    })
    setTimeout(() => $file.click(), 20)
  }
}

// ~~ 视图

class RbViewModal extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props, inLoad: true, isHide: true, destroy: false }

    this._forceWidth = props.subView === true ? 1384 : 1404
    if ($(window).width() < 1464) this._forceWidth -= 184
  }

  render() {
    return this.state.destroy ? null : (
      <div className="modal-wrapper">
        <div className="modal rbview" ref={(c) => (this._$rbview = c)}>
          <div className="modal-dialog">
            <div className="modal-content" style={{ width: this._forceWidth }}>
              <div className={`modal-body iframe rb-loading ${this.state.inLoad === true && 'rb-loading-active'}`}>
                <iframe
                  data-subview={this.props.subView || false}
                  ref={(c) => (this._$iframe = c)}
                  className={this.state.isHide ? 'invisible' : ''}
                  src={this.state.showAfterUrl || 'about:blank'}
                  frameBorder="0"
                  scrolling="no"
                />
                <RbSpinner />
              </div>
            </div>
          </div>
        </div>
      </div>
    )
  }

  componentDidMount() {
    const $root = $(this._$rbview)
    const $rootp = $root.parent().parent()
    const $mc = $root.find('.modal-content')
    const that = this
    $root
      .on('hidden.bs.modal', function () {
        $mc.css({ 'margin-right': -1500 })
        that.setState({ inLoad: true, isHide: true })
        if ($('.modal.rbview').length <= 1) location.hash = '!/View/'

        // SubView 子视图不保持
        if (that.state.disposeOnHide === true) {
          $root.modal('dispose')
          that.setState({ destroy: true }, () => {
            RbViewModal.holder(that.state.id, 'DISPOSE')
            $unmount($rootp)
          })
        }
      })
      .on('shown.bs.modal', function () {
        $mc.css('margin-right', 0)
      })
    this.show()
  }

  hideLoading() {
    this.setState({ inLoad: false, isHide: false })
  }

  showLoading() {
    this.setState({ inLoad: true, isHide: true })
  }

  show(url, option) {
    let urlChanged = true
    if (url && url === this.state.url) urlChanged = false
    option = option || {}
    url = url || this.state.url

    this.setState({ ...option, url: url, inLoad: urlChanged, isHide: urlChanged }, () => {
      $(this._$rbview).modal({ show: true, backdrop: true, keyboard: false })
      setTimeout(() => {
        this.setState({ showAfterUrl: this.state.url })
      }, 210) // 0.2s

      // v4.4
      typeof this.props.onUrlChanged === 'function' && this.props.onUrlChanged(url)
    })
  }

  hide() {
    $(this._$rbview).modal('hide')
  }

  // -- Usage

  /**
   * @param {object} props
   * @param {boolean} subView
   */
  static create(props, subView) {
    if (props.id) props.id = props.id.toLowerCase()

    this.__HOLDERs = this.__HOLDERs || {}
    this.__HOLDERsStack = this.__HOLDERsStack || []
    const that = this
    let viewUrl = `${rb.baseUrl}/app/${props.entity}/view/${props.id}`
    if (!props.entity) {
      viewUrl = `${rb.baseUrl}/app/redirect?id=${props.id}&type=newtab`
      subView = true
    }

    if (subView) {
      renderRbcomp(<RbViewModal url={viewUrl} id={props.id} disposeOnHide subView />, function () {
        that.__HOLDERs[props.id] = this
        that.__HOLDERsStack.push(this)
      })
    } else {
      if (this.__HOLDER) {
        this.__HOLDER.show(viewUrl)
        this.__HOLDERs[props.id] = this.__HOLDER
      } else {
        renderRbcomp(<RbViewModal url={viewUrl} id={props.id} />, function () {
          that.__HOLDERs[props.id] = this
          that.__HOLDERsStack.push(this)
          that.__HOLDER = this
        })
      }

      // 刷新可打开
      if (RbViewModal.mode === 1 || RbViewModal.mode === 3 || RbViewModal.mode === 4) {
        if (props.entity) location.hash = `!/View/${props.entity}/${props.id}`
      }
    }
  }

  /**
   * 获取视图
   * @param {string} id
   * @param {string} action [DISPOSE|HIDE|LOADING]
   */
  static holder(id, action) {
    this.__HOLDERs = this.__HOLDERs || {}
    this.__HOLDERsStack = this.__HOLDERsStack || []

    if (action === 'DISPOSE') {
      delete this.__HOLDERs[id]
      this.__HOLDERsStack.pop() // 销毁后替换
      this.__HOLDERsStack.forEach((x) => {
        if (x.props.id === id) this.__HOLDERs[id] = x
      })
    } else if (action === 'HIDE') {
      this.__HOLDERs[id] && this.__HOLDERs[id].hide()
    } else if (action === 'LOADING') {
      this.__HOLDERs[id] && this.__HOLDERs[id].showLoading()
    } else {
      return this.__HOLDERs[id]
    }
  }

  /**
   * 当前主视图
   */
  static currentHolder(reload) {
    if (reload && this.__HOLDER) {
      this.__HOLDER.showLoading()
      this.__HOLDER._$iframe.contentWindow.location.reload()
    }
    return this.__HOLDER
  }

  /**
   * v4.4 打开视图
   * @param {object} props
   * @param {boolean} subView
   * @param {boolean} forceOpenNewTab
   */
  static openView(props, subView, forceOpenNewTab) {
    // 新窗口
    if (rb.__LAB_FORCEOPENNEWTAB44 || forceOpenNewTab) {
      if (props.url) window.open(props.url)
      else if (props.id) window.open(`${rb.baseUrl}/app/redirect?id=${props.id}&type=newtab`)
      else console.error('RbViewModal.openView: props.url or props.id is required')

      // ~
    } else {
      // 优先父级
      const _RbViewModal = parent && parent.RbViewModal ? parent.RbViewModal : window.RbViewModal
      _RbViewModal.create(props, subView)
    }
  }
}
