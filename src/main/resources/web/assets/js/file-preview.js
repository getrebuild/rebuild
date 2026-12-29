/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* eslint-disable react/no-unknown-property */

// ~~ 图片/文档预览

const TYPE_TEXTS_CODE44 = ['.xml', '.json', '.md', '.yml', '.css', '.js', '.htm', '.html', '.sql', '.conf', '.sh', '.bat', '.java', '.ini']
const TYPE_TEXTS = ['.txt', '.log', ...TYPE_TEXTS_CODE44]
const TYPE_DOCS = ['.doc', '.docx', '.xls', '.xlsx', '.ppt', '.pptx', '.pdf'] // .rtf, .csv
const TYPE_IMGS = ['.jpg', '.jpeg', '.gif', '.png', '.bmp', '.jfif', '.webp']
const TYPE_AUDIOS = ['.mp3', '.wma', '.m4a', '.flac', '.ogg', '.acc']
const TYPE_VIDEOS = ['.mp4', '.wmv', '.mov', '.avi', '.mkv', '.webm', '.m4v', '.mpg', '.mpge']

// 点击遮罩关闭预览
const HIDE_ONCLICK = false

// eslint-disable-next-line no-unused-vars
class RbPreview extends React.Component {
  constructor(props) {
    super(props)
    this.state = { currentIndex: props.currentIndex || 0, inLoad: true }

    let init = $storage.get('rb-preview-fullwidth')
    if (init) this.state.fullwidth = init === 'true'
    else this.state.fullwidth = props.fullwidth || false
  }

  render() {
    let currentUrl = ''
    let downloadUrl = ''
    let fileName = ''
    let previewContent = null

    if (this.props.richContent) {
      const $node = this.props.richContent
      if ($node.is('.echarts-rendered')) fileName = $L('图表')
      else if ($node.is('.mermaid')) fileName = '图表'
      else if ($node.is('.html-rendered')) fileName = $L('网页')
      else fileName = $L('代码')
    } else {
      currentUrl = this.props.urls[this.state.currentIndex]
      fileName = $fileCutName(currentUrl)
      downloadUrl = this._buildAbsoluteUrl(currentUrl, 'attname=' + $encode(fileName))
      if (this._isImage(fileName)) previewContent = this.renderImage()
      else if (this._isDoc(fileName)) previewContent = this.renderDoc()
      else if (this._isText(fileName)) previewContent = this.renderText(fileName)
      else if (this._isAudio(fileName)) previewContent = this.renderAudio()
      else if (this._isVideo(fileName)) previewContent = this.renderVideo()
    }

    // Has error
    if (!this.props.richContent && (this.state.errorMsg || !previewContent)) {
      previewContent = (
        <div className="unsupports shadow-lg rounded bg-light">
          <h4 className="mt-1">{this.state.errorMsg || $L('暂不支持此类型文件的预览')}</h4>
          <a className="link J_downloadUrl" target="_blank" rel="noopener noreferrer" href={downloadUrl}>
            <i className="zmdi zmdi-download icon mr-1" />
            {$L('下载文件')}
          </a>
        </div>
      )
    }

    const isRich = !!this.props.richContent
    const xdoc433 = !isRich && (this._isDoc(fileName) || this._isText(fileName))
    const md433 = !isRich && fileName.toLowerCase().endsWith('.md')
    const pdf433 = !isRich && fileName.toLowerCase().endsWith('.pdf')

    return (
      <RF>
        <div className={`preview-modal ${this.state.inLoad ? 'hide' : ''} ${isRich ? 'rich-preview' : ''} file-${$fileExtName(fileName)}`} ref={(c) => (this._dlg = c)} tabIndex="-1">
          <div className="preview-header">
            <div className="float-left">
              <h5>
                {fileName}
                {this.props.shareBy && <small className="ml-1">{$L('由 %s 分享', this.props.shareBy)}</small>}
              </h5>
            </div>
            <div className="float-right">
              {(xdoc433 || md433 || pdf433) && (
                <a
                  title={$L('适应屏幕')}
                  className="d-none d-sm-inline-block"
                  onClick={() => this.setState({ fullwidth: !this.state.fullwidth }, () => $storage.set('rb-preview-fullwidth', this.state.fullwidth))}>
                  <i className="mdi mdi-fit-to-screen-outline fs-19" />
                </a>
              )}
              {this.props.id && (this._isDoc(fileName) || md433) && (
                <a href={`${rb.baseUrl}/filex/editor?src=${this.props.id}`} target="_blank" title={$L('在线编辑')}>
                  <i className="mdi mdi-file-document-edit fs-17" />
                </a>
              )}
              {rb.fileSharable && rb.currentUser && !this.props.noShare && (
                <a onClick={this.share} className="J_shareFile" title={$L('分享')}>
                  <i className="zmdi zmdi-share fs-17" />
                </a>
              )}
              <a title={$L('下载')} className="J_downloadUrl" target="_blank" rel="noopener noreferrer" href={downloadUrl}>
                <i className="zmdi zmdi-download" />
              </a>
              {!this.props.unclose && (
                <a title={`${$L('关闭')} (ESC)`} onClick={this.hide}>
                  <i className="zmdi zmdi-close" />
                </a>
              )}
            </div>
            <div className="clearfix" />
          </div>
          <div className="preview-body" onClick={HIDE_ONCLICK ? this.hide : () => {}} ref={(c) => (this._previewBody = c)}>
            {previewContent}
          </div>
        </div>
      </RF>
    )
  }

  renderImage() {
    return (
      <RF>
        <div className="fp-content">
          {!this.state.imgRendered && (
            <div className="must-center">
              <RbSpinner fully />
            </div>
          )}
          <span className="img-zoom" ref={(c) => (this._$imgZoom = c)}>
            <img
              className={!this.state.imgRendered ? 'hide' : ''}
              src={this._buildAbsoluteUrl(null, 'imageView2/2/w/1000/interlace/1/q/100')}
              alt="Loading"
              onLoad={() => this.setState({ imgRendered: true })}
              onError={() => {
                RbHighbar.error($L('无法读取图片'))
                setTimeout(() => this.hide(), 1000)
                // Qiniu: {"error":"xxx is not within the limit, area is out of range [1, 24999999]"}
              }}
            />
          </span>
        </div>
        <div className="oper-box-wrap">
          {this.props.urls.length > 1 && (
            <div className="oper-box">
              <a className="arrow float-left" onClick={this._prevImage} title={$L('上一个')}>
                <i className="zmdi zmdi-chevron-left" />
              </a>
              <span>
                {this.state.currentIndex + 1} / {this.props.urls.length}
              </span>
              <a className="arrow float-right" onClick={this._nextImage} title={$L('下一个')}>
                <i className="zmdi zmdi-chevron-right" />
              </a>
            </div>
          )}
          <div className="oper-box">
            <a className="arrow float-left" onClick={this._rotateImage} title={$L('旋转')}>
              <i className="mdi mdi-rotate-right" />
            </a>
            <a className="arrow float-right" onClick={this._screenImage} title={$L('查看原图')}>
              <i className="mdi mdi-fit-to-screen-outline" />
            </a>
          </div>
        </div>
      </RF>
    )
  }

  renderDoc() {
    return (
      <div className={`container fp-content ${this.state.fullwidth && 'fullwidth'}`}>
        <div className="iframe">
          {!this.state.docRendered && (
            <div className="must-center">
              <RbSpinner fully />
            </div>
          )}
          <iframe className={!this.state.docRendered ? 'hide' : ''} src={this.state.previewUrl || ''} onLoad={() => this.setState({ docRendered: true })} frameBorder="0" scrolling="no" />
        </div>
      </div>
    )
  }

  renderText(fileName) {
    let showMd = fileName && fileName.toLowerCase().endsWith('.md')
    if (showMd && this.state._showMd === false) showMd = false

    let content = null
    if (this.state.previewText === '') {
      content = <i className="text-muted">{$L('无')}</i>
    } else if (this.state.previewText) {
      content = showMd ? (
        <div className="p-4 markdown-body fs-14">
          <Md2Html markdown={this.state.previewText} csrfToken={this.props.csrfToken} />
        </div>
      ) : (
        <pre className="mb-0">{this.state.previewText}</pre>
      )
    }

    let isTextCode = this._isSpecType(fileName, TYPE_TEXTS_CODE44)
    isTextCode = false // 先关闭
    return (
      <div className={`container fp-content ${this.state.fullwidth && 'fullwidth'}`}>
        <div className={`iframe text ${isTextCode && 'text-code'}`}>
          {this.state.previewText || this.state.previewText === '' ? (
            content
          ) : (
            <div className="must-center d-inline-block">
              <RbSpinner fully />
            </div>
          )}
        </div>
      </div>
    )
  }

  renderAudio() {
    return (
      <div className="container fp-content">
        <div className="audio must-center">
          <audio src={this._buildAbsoluteUrl()} controls controlsList="nodownload" style={{ width: 500 }}>
            {$L('你的浏览器不支持此功能')}
          </audio>
        </div>
      </div>
    )
  }

  renderVideo() {
    const whs = {
      height: Math.max($(window).height() - 100, 100),
      width: Math.min(Math.max($(window).width() - 100, 100), 1200),
    }

    return (
      <div className="container fp-content">
        <div className="video must-center">
          <video src={this._buildAbsoluteUrl()} {...whs} controls controlsList="nodownload" className="bg-dark">
            {$L('你的浏览器不支持此功能')}
          </video>
        </div>
      </div>
    )
  }

  componentDidMount() {
    this.__modalOpen = $(document.body).hasClass('modal-open')
    if (!this.__modalOpen) $(document.body).addClass('modal-open')
    this.setState({ inLoad: false })

    const that = this

    // ESC 关闭（capture 优先于 rb-page 及 Bootstrap modal 的 keydown，避免连带关闭底层弹窗）
    this._escHandler = (e) => {
      if (e.keyCode !== 27 || this._hasOverlayAbove()) return
      e.preventDefault()
      e.stopImmediatePropagation()
      this.hide()
    }
    document.addEventListener('keydown', this._escHandler, true)

    // 富内容全屏
    if (this.props.richContent) {
      const $node = this.props.richContent
      this._$placeholder = $('<div></div>')
      $node.after(this._$placeholder)
      $(this._previewBody).append($node)

      const chart = $node.data('echarts-instance')
      if (chart) $setTimeout(() => chart.resize(), 50, 'rich-fs-open')
      return
    }

    const currentUrl = this.props.urls[this.state.currentIndex]
    const fileName = $fileCutName(currentUrl)
    if (this._isDoc(fileName)) {
      const setPreviewUrl = function (url) {
        that.setState({ previewUrl: $buildPreviewUrl(url), errorMsg: null })
      }

      if ($isFullUrl(currentUrl)) {
        setPreviewUrl(currentUrl)
      } else {
        $.get(`/filex/make-url?url=${currentUrl}`, (res) => {
          if (res.error_code > 0) this.setState({ errorMsg: res.error_msg })
          else setPreviewUrl(res.data.publicUrl)
        })
      }
    } else if (this._isText(fileName)) {
      $.ajax({
        url: `/filex/read-raw?url=${$encode(currentUrl)}&cut=20`,
        type: 'GET',
        dataType: 'text',
        success: function (raw) {
          that.setState({ previewText: raw })
        },
        error: function (res) {
          if (res.status > 0) RbHighbar.error(`${$L('无法读取文件')} (${res.status})`)
          that.hide()
        },
      })
    } else if (this._isImage(fileName)) {
      $(document).on('mousewheel.image-zoom', (e) => {
        const value = e.originalEvent.wheelDelta || -e.originalEvent.detail
        const delta = Math.max(-1, Math.min(1, value))
        this._zoomImage(delta < 0 ? -10 : 10)
      })
      // // Move
      $(this._$imgZoom).draggable({
        cursor: 'move',
      })
    }

    $(document).on('keyup.esc-hide', function (e) {
      // for image
      if (e.keyCode === 37 || e.keyCode === 39) {
        if (that.props.urls.length > 1) {
          e.keyCode === 37 ? that._prevImage() : that._nextImage()
        }
      }
    })

    $addResizeHandler(function () {
      $(that._previewBody)
        .find('>div.fp-content')
        .height($(window).height() - 60)
    })()

    setTimeout(() => {
      // in `/s/`
      $('.sharebox.must-center').remove()
      window.focus()
    }, 400)
  }

  componentWillUnmount() {
    if (this._escHandler) document.removeEventListener('keydown', this._escHandler, true)
    if (!this.__modalOpen) $(document.body).removeClass('modal-open')
    $(document).off('keyup.esc-hide mousewheel.image-zoom')
  }

  // 预览上方是否还有更高的弹窗（如分享框 FileShare）
  _hasOverlayAbove() {
    const zIndex = parseInt($(this._dlg).css('z-index')) || 1099
    let above = false
    $('.modal.show').each(function () {
      if ((parseInt($(this).css('z-index')) || 0) > zIndex) {
        above = true
        return false
      }
    })
    return above
  }

  hide = () => {
    // 富内容移回原位
    if (this.props.richContent && this._$placeholder) {
      const $node = this.props.richContent
      this._$placeholder.after($node)
      this._$placeholder.remove()

      const chart = $node.data('echarts-instance')
      if (chart) $setTimeout(() => chart.resize(), 50, 'rich-fs-close')
    }
    if (!this.props.unclose) $unmount($(this._dlg).parent(), 1)
  }

  share = () => {
    const currentUrl = this.props.urls[this.state.currentIndex]
    renderRbcomp(<FileShare file={currentUrl} />)
  }

  _buildAbsoluteUrl(url, params) {
    if (!url) url = this.props.urls[this.state.currentIndex]
    url = $isFullUrl(url) ? url : `${rb.baseUrl}/filex/${(params || '').includes('imageView2') ? 'img' : 'download'}/${url}`

    if (params) {
      url += url.contains('?') ? '&' : '?'
      url += params
    }
    return url
  }

  _isImage(url) {
    return this._isSpecType(url, TYPE_IMGS)
  }

  _isDoc(url) {
    return this._isSpecType(url, TYPE_DOCS)
  }

  _isAudio(url) {
    return this._isSpecType(url, TYPE_AUDIOS)
  }

  _isVideo(url) {
    return this._isSpecType(url, TYPE_VIDEOS)
  }

  _isText(url) {
    return this._isSpecType(url, TYPE_TEXTS)
  }

  _isSpecType(url, types) {
    url = url.toLowerCase()
    for (let i = 0; i < types.length; i++) {
      if (url.endsWith(types[i])) return true
    }
    return false
  }

  // for IMAGE

  _prevImage = () => {
    let ci = this.state.currentIndex
    if (ci <= 0) ci = this.props.urls.length
    this.setState({ currentIndex: ci - 1, imgRendered: false })
    this._resetImage()
  }
  _nextImage = () => {
    let ci = this.state.currentIndex
    if (ci + 1 >= this.props.urls.length) ci = -1
    this.setState({ currentIndex: ci + 1, imgRendered: false })
    this._resetImage()
  }
  _rotateImage = () => {
    this._rotateImageValue = this._rotateImageValue || 0
    if (this._rotateImageValue >= 270) this._rotateImageValue = -90

    this._rotateImageValue += 90
    $(this._$imgZoom).find('img').css('transform', `rotate(${this._rotateImageValue}deg)`)
  }
  _screenImage = () => {
    const $img = $(this._$imgZoom).find('img')
    const src = $img.attr('src')
    const srcNew = src.split('?imageView2')[0]
    if (src !== srcNew) $img.attr('src', srcNew)
    this._resetImage()
  }
  _zoomImage = (delta) => {
    let v = this._zoomImageValue || 1
    v += delta > 0 ? 0.1 : -0.1
    v = Math.max(0.2, Math.min(5, v))

    $(this._$imgZoom).css('transform', `scale(${v})`)
    this._zoomImageValue = v
  }
  _resetImage() {
    $(this._$imgZoom).find('img').css({ transform: 'rotate(0deg)' })
    $(this._$imgZoom).css({ transform: 'scale(1)', left: 'auto', top: 'auto' })
    this._zoomImageValue = 1
    this._rotateImageValue = 0
  }

  // -- Usage

  /**
   * @param {*} urls string or array of URL
   * @param {*} index
   * @param {*} id
   * @param {*} noShare 不显示分享按钮
   */
  static create(urls, index, id, noShare) {
    // DOM 节点 = 富内容全屏（不跨窗口，节点属于当前文档）
    if (urls && urls.jquery) {
      renderRbcomp(<RbPreview richContent={urls} />)
      return
    }

    // v4.4.2 使用父级窗口
    if (window.top !== window.self && parent && parent.RbPreview) {
      parent.RbPreview.create(urls, index, id, noShare)
      return
    }

    if (!urls) return
    if (typeof urls === 'string') urls = [urls]
    renderRbcomp(<RbPreview urls={urls} currentIndex={index || 0} id={id} noShare={noShare} />)
  }
}

// ~ 共享
const EXPIRES_TIME = [
  [60, 1 + $L('小时')],
  [360, 6 + $L('小时')],
  [720, 12 + $L('小时')],
  [1440, 1 + $L('天')],
  [4320, 3 + $L('天')],
  [10080, 7 + $L('天')],
  [0, $L('永久')],
]

class FileShare extends RbAlert {
  constructor(props) {
    super(props)
    this._zIndex = 1100
  }

  renderContent() {
    return (
      <div className="file-share rbalert-form-sm">
        <div className="form-group mb-2">
          <label className="text-dark text-bold">{this.props.title || $L('分享链接')}</label>
          <div className="input-group input-group-sm">
            <input className="form-control form-control-sm bg-transparent text-dark" value={this.state.shareUrl || ''} readOnly onClick={(e) => $(e.target).select()} />
            <span className="input-group-append">
              <button type="button" className="btn btn-secondary" ref={(c) => (this._$copy = c)} title={$L('复制')}>
                <i className="icon mdi mdi-content-copy" />
              </button>
            </span>
            <span className="input-group-append">
              <button type="button" className="btn btn-secondary dropdown-toggle" title={$L('二维码')} data-toggle="dropdown">
                <i className="icon zmdi zmdi-mdi-qrcode" />
              </button>
              <div className="dropdown-menu dropdown-menu-right p-0">
                <div className="p-1">
                  <img alt="QRCODE" src={`${rb.baseUrl}/commons/barcode/render-qr?w=185&t=${$encode(this.state.shareUrl)}`} />
                </div>
              </div>
            </span>
          </div>
        </div>
        {this.props.pubShare ? (
          <div className="mt-4" />
        ) : (
          <div className="expires">
            <ul className="list-unstyled">
              {EXPIRES_TIME.map((item) => {
                return (
                  <li key={`time-${item[0]}`} className={`list-inline-item ${this.state.time === item[0] && 'active'}`}>
                    <a onClick={(e) => this._changeTime(e)} data-time={item[0]} _title={` ${$L('有效')}`}>
                      {item[1]}
                    </a>
                  </li>
                )
              })}
            </ul>
          </div>
        )}
      </div>
    )
  }

  componentDidMount() {
    super.componentDidMount && super.componentDidMount()

    if (this.props.pubShare) {
      this._loadPubShare()
      return
    }

    this._filePath = this.props.file
    if ($regex.isId(this.props.file)) {
      $.get(`/files/check-readable?id=${this.props.file}`, (res) => {
        if (res.data) {
          this._filePath = res.data
          this._loadExists()
        } else {
          RbHighbar.create($L('你没有查看此文件的权限'))
        }
      })
    } else {
      this._loadExists()
    }
  }

  // 公开会话分享
  _loadPubShare() {
    const { agentId, vkey, chatid } = this.props.pubShare
    $.get(`/aibot/pub/${agentId}/chat-share?chatid=${chatid || ''}&vkey=${$encode(vkey || '')}`, (res) => {
      if (res.error_code > 0) {
        RbHighbar.create(res.error_msg || $L('分享失败'))
        return
      }
      this._showShareUrl((res.data || {}).shareUrl)
    })
  }

  // 已有有效分享则直接使用，避免打开弹窗即重置有效期
  _loadExists() {
    $.get(`/filex/is-make-share?longUrl=${$encode(this._filePath)}`, (res) => {
      if (res.data) this._showShareUrl(res.data)
      else this._changeTime()
    })
  }

  _changeTime(e) {
    const t = e ? ~~e.target.dataset.time : EXPIRES_TIME[0][0]
    if (this.state.time === t) return
    this.setState({ time: t }, () => {
      $.get(`/filex/make-share?url=${$encode(this._filePath)}&time=${t}`, (res) => {
        this._showShareUrl((res.data || {}).shareUrl)
      })
    })
  }

  _showShareUrl(shareUrl) {
    this.__shareUrl = shareUrl
    this.setState({ shareUrl: shareUrl })

    $(this._$copy)
      .off('click')
      .on('click', () => $clipboard2(this._$copy, this.__shareUrl))
  }
}

// 是否图片
// eslint-disable-next-line no-unused-vars
function $isImage(name) {
  return TYPE_IMGS.includes('.' + $fileExtName(name.toLowerCase()))
}

// 是否视频
// eslint-disable-next-line no-unused-vars
function $isVideo(name) {
  return TYPE_VIDEOS.includes('.' + $fileExtName(name.toLowerCase()))
}

// 预览地址
function $buildPreviewUrl(url) {
  let previewUrl = rb._officePreviewUrl || 'https://view.officeapps.live.com/op/embed.aspx?src='
  let isOoPreview = previewUrl.includes('/commons/file-preview?src=')

  // v4.3.3 pdfjs
  if (!isOoPreview && $fileCutName(url).toLowerCase().endsWith('.pdf')) {
    previewUrl = `${rb.baseUrl}/assets/lib/pdfjs/web/viewer.html?file=${$encode(url)}&theme=dark`
  } else {
    if (isOoPreview) previewUrl = rb.baseUrl + previewUrl
    previewUrl += $encode(url)
  }
  return previewUrl
}
