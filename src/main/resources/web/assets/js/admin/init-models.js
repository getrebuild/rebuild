/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// 初始导入实体

// eslint-disable-next-line no-unused-vars
class InitModels extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props, installMode: props.onboarding ? 'ai' : 'package', aiConfigured: false }
  }

  render() {
    const mode = this.state.installMode

    if (!this.props.onboarding) {
      return <div className="init-models">{this._renderPackage()}</div>
    }

    return (
      <div className="init-models">
        <ul className="nav nav-tabs nav-tabs-segment mx-auto">
          <li className="nav-item">
            <a className={`nav-link${mode === 'ai' ? ' active' : ''}`} role="button" onClick={() => this._switchMode('ai')}>
              {$L('AI 智能搭建')}
            </a>
          </li>
          <li className="nav-item">
            <a className={`nav-link${mode === 'package' ? ' active' : ''}`} role="button" onClick={() => this._switchMode('package')}>
              {$L('应用商店')}
            </a>
          </li>
        </ul>

        <div className="tab-content p-0" style={{ margin: '40px 0' }}>
          <div className={`tab-pane${mode === 'ai' ? ' active' : ''}`}>{this._renderAiBuild()}</div>
          <div className={`tab-pane${mode === 'package' ? ' active' : ''}`}>{this._renderPackage()}</div>
        </div>
      </div>
    )
  }

  _renderPackage() {
    const hasEntities = !!(window.__PageConfig && window.__PageConfig.hasEntities)
    const packageDisabled = !!(this.state.uploading || hasEntities)
    return (
      <RF>
        <div className="install-guide">
          <h5>{$L('导入应用资源包')}</h5>
          <p className="link">{WrapHtml($L('到 [REBUILD 应用商店](https://getrebuild.com/store/) 挑一套现成的业务系统，下载应用资源包上传，一次装好不用从零搭建。'))}</p>
        </div>
        <div className="file-select">
          <input type="file" className="inputfile" id="upload-rbsystem-package" accept=".rbspkg" data-local="temp" ref={(c) => (this._$upload = c)} disabled={packageDisabled} />
          <label htmlFor="upload-rbsystem-package" className="btn-secondary mb-0" disabled={packageDisabled}>
            <i className="zmdi zmdi-upload" />
            {this.state.uploading ? <span className="text-muted">{$L('上传中...')}</span> : <span>{$L('选择文件')}</span>}
          </label>
          {this.state.rbsystemPackage && (
            <span className="ml-2 text-bold">
              <i className="mdi-package-check mdi mr-1" />
              {$fileCutName(this.state.rbsystemPackage)}
            </span>
          )}
        </div>
        {hasEntities && <RbAlertBox message={$L('应用资源包仅支持全新安装时使用')} className="mb-0 mt-4" />}
      </RF>
    )
  }

  _renderAiBuild() {
    return (
      <div className="install-guide">
        <h5>{$L('一句话把系统搭起来')}</h5>
        <p className="link">{WrapHtml($L('告诉 [Rex AI](https://getrebuild.com/features/ai-build) 你打算做什么，它会自动完成建模、建实体、配触发器、搭页面，再按提示补充细节。'))}</p>
        <p className="text-muted mb-3">{$L('使用前需要先在 管理中心 - Rex AI 接入模型')}</p>
        {this.state.aiConfigured ? (
          <button type="button" className="btn btn-primary" onClick={this._openAiBuild}>
            {$L('开始搭建')}
          </button>
        ) : (
          <a className="btn btn-primary" href={`${rb.baseUrl}/admin/integration/aibot`} target="_blank" rel="noopener">
            {$L('去接入')}
          </a>
        )}
      </div>
    )
  }

  _openAiBuild = () => {
    window.AiBot && window.AiBot.init({ preset: { content: $L('帮我搭建一套业务系统。先向我确认业务需求和需要的模块，确认后再创建。'), autoSend: true } })
  }

  _switchMode(mode) {
    this.setState({ installMode: mode }, () => this._notifyChange())
  }

  _notifyChange() {
    typeof this.props.onChange === 'function' && this.props.onChange()
  }

  componentDidMount() {
    if (this._$upload) {
      $createUploader(
        this._$upload,
        () => this.setState({ uploading: true }),
        (result) => {
          this.setState({ rbsystemPackage: result.key, uploading: false }, () => this._notifyChange())
        },
        () => this.setState({ uploading: false }),
      )
    }
    $.get('/aibot/check-configured', (res) => {
      if (res.error_code === 0) this.setState({ aiConfigured: !!res.data })
    })
    typeof this.props.onLoad === 'function' && this.props.onLoad()
  }

  getMode() {
    return this.state.installMode
  }

  getPackage() {
    return this.state.rbsystemPackage || null
  }
}
