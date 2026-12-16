/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* global Chat, mermaid */

const _chatMarked = new marked.Marked({
  renderer: {
    code({ text, lang }) {
      // ```echarts
      if (lang === 'echarts' || lang === 'echart') {
        const safe = String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        return `<div class="echarts-to-render">${safe}</div>`
      }
      // ```mermaid
      if (lang === 'mermaid') {
        const safe = String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        return `<div class="mermaid-to-render">${safe}</div>`
      }
      // ```html
      if (lang === 'html' || lang === 'htm') {
        const safe = String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        return `<div class="html-to-render">${safe}</div>`
      }
      return false
    },
    html({ text }) {
      // 原始 HTML 一律转义：AI 回复与公开访客内容不可信，防止 XSS
      return String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    },
    link({ href, title, tokens }) {
      const text = this.parser.parseInline(tokens)
      if (!/^https?:\/\//i.test(href) && !href.startsWith('/')) return text

      let safeHref = href
      try {
        const url = new URL(href, window.location.href)
        if (url.hostname !== window.location.hostname) {
          safeHref = `${rb.baseUrl}/commons/url-safe?url=${encodeURIComponent(href)}`
        }
      } catch (e) {
        safeHref = `${rb.baseUrl}/commons/url-safe?url=${encodeURIComponent(href)}`
      }

      const escAttr = (s) => String(s).replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;')
      let out = `<a href="${escAttr(safeHref)}"`
      if (title) out += ` title="${escAttr(title)}"`
      out += ` target="_blank" rel="noopener noreferrer">${text}</a>`
      return out
    },
  },
})

let __evt_ScrollToBottomStop = false
let __streamController = null

var STALL_HINT_DELAY = 3000
var STALL_HINTS_INIT = ['马上就好...', '稍等一下...', '快好了..']
// 流式响应空闲超时（长时间无任何数据视为后端挂起）
var STREAM_IDLE_TIMEOUT = 120000

// eslint-disable-next-line no-unused-vars
class Chat extends React.Component {
  constructor(props) {
    super(props)
    this.state = {
      ...props,
      messages: [],
      agents: null,
      agentId: null,
      defaultDisabled: false,
      skills: [],
    }
    this._preset = props.preset
    this._chatStarted = false
  }

  render() {
    return (
      <RF>
        <div className={`chat ${this.props.standalone ? 'chat-standalone' : ''}`} ref={(c) => (this._$chat = c)}>
          <ChatMessages _Chat={this} agents={this.state.agents} agentId={this.state.agentId} agentIcon={this.currentAgentIcon()} ref={(c) => (this._ChatMessages = c)} />
          <ChatInput _Chat={this} ref={(c) => (this._ChatInput = c)} />
        </div>
        <ChatSidebar _Chat={this} ref={(c) => (this._ChatSidebar = c)} />
      </RF>
    )
  }

  componentDidMount() {
    this.initChat(this.state.chatid, this.props.agentId)

    $(this._$chat).on('click.sidebar-hide', (e) => {
      if (this.props.standalone && window.innerWidth >= 900) return

      const $e = $(e.target)
      if ($e.hasClass('chat-sidebar') || $e.parents('.chat-sidebar')[0]);
      else {
        this.toggleSidebar(false)
      }
    })
  }

  componentDidUpdate(props, prevState) {
    if (this.state.chatid !== prevState.chatid) {
      typeof this.props.onChatidChanged === 'function' && this.props.onChatidChanged(this.state.chatid)
    }
    if (this.state.agentId !== prevState.agentId || this.state.agents !== prevState.agents || this.state.chatid !== prevState.chatid) {
      this.refreshAgentTitle()
    }
  }

  getCurrentAgent() {
    const agents = this.state.agents || []
    const current = agents.find((a) => (a.id || null) === (this.state.agentId || null))
    if (current) return current
    // 指定了智能体但已不可用时返回 null，避免误显示其他智能体
    return this.state.agentId ? null : agents[0]
  }

  // 当前智能体的功能开关（allowUpload/allowSkill），未配置时视为不允许
  agentFeature(feat) {
    const current = this.getCurrentAgent()
    if (!current) return true
    return current[feat] === true
  }

  // 当前所选智能体的图标，默认助手返回 null（沿用 RB logo）
  currentAgentIcon() {
    if (!this.state.agentId) return null
    const current = this.getCurrentAgent()
    return (current && current.icon) || 'mdi-shimmer'
  }

  // 标题栏仅在对话开始后显示智能体，欢迎页切换不改变标题
  refreshAgentTitle() {
    if (!this._chatStarted) return
    const current = this.getCurrentAgent()
    typeof this.props.onAgentChanged === 'function' && this.props.onAgentChanged(current && current.id ? current : null)
  }

  // 切换智能体即开新会话，沿用上次选择的 agent
  switchAgent(agentId) {
    if (this._ChatInput && this._ChatInput.state.postState !== 0) return
    agentId = agentId || null
    if (agentId === (this.state.agentId || null)) return
    if (agentId === null) $storage.remove('__AiBotLastAgent')
    else $storage.set('__AiBotLastAgent', agentId)
    this.initChat(null, agentId, true)
  }

  componentWillUnmount() {
    this._stopPendingPoll()
    $(this._$chat).off('click.chat-hide')
  }

  // agentId 未指定（undefined）时沿用上次选择的 agent，指定 null 则为默认 agent
  // keepView 为 true 时保留当前欢迎页内容，避免切换智能体时闪白
  initChat(chatid, agentId, keepView) {
    const useLastAgent = agentId === undefined && !chatid

    this._stopPendingPoll()
    this._chatStarted = false
    this._notifyPending = null

    // 切换会话时仅中断前端流，后端继续完成并保存完整内容
    if (__streamController) {
      __streamController.abort()
      __streamController = null
    }

    this.setState({ chatid: chatid || null, agentId: agentId || null, viewing: null, defaultDisabled: false })
    if (!keepView) this._ChatMessages.setMessages([], true, null)
    // 新会话标题回到默认智能体名称（默认智能体禁用时同样使用）
    if (!chatid && !keepView && typeof this.props.onAgentChanged === 'function') this.props.onAgentChanged(null)
    // 新会话聚焦输入框，切换智能体（keepView）及手机版不聚焦
    this._ChatInput.reset(!chatid && !keepView && window.innerWidth >= 900)
    const _preset = this._preset
    this._preset = null
    this._ChatSidebar.setState({ current: null })

    $.get(`/aibot2/post/chat-init?chatid=${chatid || ''}&agent=${agentId || ''}`, (res) => {
      if (res.error_code === 0) {
        const d = res.data || {}
        if (d._chatid) {
          this.setState({ chatid: d._chatid })
          this._ChatSidebar.setState({ current: d._chatid })
        }
        const agents = d.agents || []
        if (useLastAgent) {
          const last = $storage.get('__AiBotLastAgent')
          if (last && agents.some((a) => (a.id || null) === last)) {
            // 递归重新初始化，未消费的 preset 需带过去
            this._preset = _preset
            this.initChat(null, last)
            return
          }
        }
        this._chatStarted = !!chatid || (d.messages || []).some((m) => m.role === 'user')
        this.setState({
          agents,
          agentId: agentId || d.agentId || null,
          skills: d.skills || [],
          viewing: d.viewing || null,
          defaultDisabled: !!d.defaultDisabled,
        })
        let messages = d.messages || []
        // 切换智能体时保留当前欢迎语，只更新推荐问题
        if (keepView) {
          const prevWelcome = this._ChatMessages._welcomeMsg
          if (prevWelcome && messages.length === 1) messages[0].content = prevWelcome.content
        }
        // 最后一条是用户消息，说明 AI 还在回答中（刷新中断场景）
        if (messages.length > 0 && messages[messages.length - 1].role === 'user') {
          messages = [
            ...messages,
            {
              role: 'assistant',
              sendResp: (onChunk) => {
                this._notifyPending = onChunk
              },
              pending: true,
            },
          ]
          this._startPendingPoll(d._chatid || chatid)
          this._ChatInput.setState({ postState: 1 })
        }

        this._ChatMessages.setMessages(messages, true, d.suggestQuestions || null)
        this._ChatMessages.scrollToBottom(true)

        if (_preset) {
          this._ChatInput.applyPreset(_preset)
        }
      } else {
        this._ChatMessages.setMessages([{ error: res.error_msg }], true)
        this._ChatMessages.scrollToBottom(true)
      }
    })
  }

  toggleSidebar(showOrHide) {
    this._ChatSidebar.toggleShow(showOrHide)
  }

  send(data, onDone) {
    this._stopPendingPoll()
    const isNewChat = !this.state.chatid
    this._ChatMessages.scrollToBottom(true)
    this._ChatMessages.appendMessage(data)
    this._chatStarted = true
    this.refreshAgentTitle()

    setTimeout(() => {
      this._ChatMessages.appendMessage({
        role: 'assistant',
        sendResp: (onChunk) => {
          $.post(`/aibot2/post/chat?chatid=${this.state.chatid || ''}&model=&noload&agent=${this.state.agentId || ''}`, JSON.stringify(data), (res) => {
            if (res._chatid) {
              this.setState({ chatid: res._chatid })
              this._ChatSidebar && this._ChatSidebar.setState({ current: res._chatid })
            }
            typeof onChunk === 'function' && onChunk({ ...res })
            typeof onChunk === 'function' && onChunk({ type: '_done' })
            typeof onDone === 'function' && onDone(res.content || '')
            this._refreshChatListOnDone(isNewChat)
          })
        },
      })
    }, 40)
  }

  sendStream(data, onDone) {
    this._stopPendingPoll()
    const isNewChat = !this.state.chatid
    this._sentIsNewChat = isNewChat
    this._ChatMessages.scrollToBottom(true)
    this._ChatMessages.appendMessage(data)
    this._chatStarted = true
    this.refreshAgentTitle()

    setTimeout(() => {
      this._ChatMessages.appendMessage({
        role: 'assistant',
        sendResp: (onChunk) => {
          this._notifyPending = onChunk
          // 累加正文内容，完成后交由调用方判断
          let fullContent = ''
          let interrupted = false
          fetchStream(
            `${rb.baseUrl}/aibot2/post/chat-stream?chatid=${this.state.chatid || ''}&model=&noload&agent=${this.state.agentId || ''}`,
            data,
            (chunk) => {
              if (chunk && chunk.reconnectable) {
                interrupted = true
                this._onStreamInterrupted(onChunk)
                return
              }
              if (chunk && chunk.type === '_chatid') this._ChatSidebar && this._ChatSidebar._loadChatList()
              if (chunk && chunk.content && !chunk.type) fullContent += chunk.content
              typeof onChunk === 'function' && onChunk(chunk)
            },
            () => {
              if (interrupted) return
              typeof onChunk === 'function' && onChunk({ type: '_done' })
              typeof onDone === 'function' && onDone(fullContent)
              this._refreshChatListOnDone(isNewChat)
            },
          )
        },
      })
    }, 20)
  }

  // 以用户输入的方式发送一条快捷消息（如卡片上的确认/取消）
  sendText(text) {
    const input = this._ChatInput
    if (!input || input.state.postState !== 0) return
    input.setState({ content: text }, () => input.hanldeSend())
  }

  // 流空闲超时或网络中断后改为轮询落库结果（后端不中断，继续生成并保存）
  _onStreamInterrupted(onChunk) {
    const chatid = this.state.chatid
    if (!chatid) {
      typeof onChunk === 'function' && onChunk({ error: $L('请求超时，请重试') })
      typeof onChunk === 'function' && onChunk({ type: '_done' })
      this._ChatInput && this._ChatInput.setState({ postState: 0 })
      return
    }

    typeof onChunk === 'function' && onChunk({ type: '_tool', content: $L('连接中断，后台仍在处理…') })
    this._notifyPending = onChunk
    this._startPendingPoll(chatid)
  }

  // 轮询检测 AI 回答是否已落库（刷新中断场景）
  _startPendingPoll(chatid) {
    this._stopPendingPoll()
    if (!chatid) return
    this._pendingChatid = chatid
    this._pendingTicks = 0

    this._pendingTimer = setInterval(() => {
      // 约 20 分钟仍未落库则放弃轮询
      if (++this._pendingTicks > 400) {
        this._stopPendingPoll()
        this._ChatInput && this._ChatInput.setState({ postState: 0 })
        if (typeof this._notifyPending === 'function') {
          this._notifyPending({ error: $L('AI 回答超时，请重新提问') })
        } else {
          this._ChatMessages.appendMessage({ error: $L('AI 回答超时，请重新提问') })
        }
        return
      }

      $.get(`/aibot2/post/chat-init?chatid=${chatid}`, (res) => {
        if (res.error_code !== 0) return
        const newMessages = res.data.messages || []
        const last = newMessages[newMessages.length - 1]
        // 最后一条变成 AI 消息，说明回答已落库
        if (last && (last.role === 'assistant' || last.role === 'ai')) {
          this._stopPendingPoll()
          this._notifyPending = null
          this._ChatMessages.setMessages(newMessages, true, null)
          this._ChatInput.setState({ postState: 0 })
          this._refreshChatListOnDone(this._sentIsNewChat)
        }
      })
    }, 3000)
  }

  _refreshChatListOnDone(isNewChat) {
    const sidebar = this._ChatSidebar
    if (!sidebar) return
    sidebar._loadChatList()
    if (isNewChat) {
      // 标题由后端异步生成，补一次刷新显示新标题
      setTimeout(() => sidebar._loadChatList(), 3000)
    }
  }

  _stopPendingPoll() {
    if (this._pendingTimer) {
      clearInterval(this._pendingTimer)
      this._pendingTimer = null
    }
    this._pendingChatid = null
    this._pendingTicks = 0
  }
}

class ChatInput extends React.Component {
  constructor(props) {
    super(props)
    this.state = { postState: 0, attach: [], activeSkill: null }
  }

  render() {
    const _Chat = this.props._Chat
    const agents = _Chat.state.agents || []
    const viewing = _Chat.state.viewing
    if (viewing) {
      return (
        <div className="chat-input-container">
          <div className="chat-input text-muted">
            <div className="w-100 text-center">
              <i className="mdi mdi-lock-outline mr-1" />
              {$L('正在查看 %s 会话，不能继续对话', viewing.owner)}
            </div>
          </div>
        </div>
      )
    }

    if (_Chat.state.agents !== null && agents.length === 0 && !_Chat.state.agentId) {
      return (
        <div className="chat-input-container">
          <div className="chat-input text-muted">
            <div className="w-100 text-center">
              <i className="mdi mdi-shimmer mr-1" />
              {$L('你暂无使用 Rex AI 的权限，请联系管理员开通')}
            </div>
          </div>
        </div>
      )
    }

    const currentId = _Chat.state.agentId || null
    const currentUnavailable = currentId !== null && !agents.some((a) => (a.id || null) === currentId)
    if (_Chat.state.agents !== null && (currentUnavailable || (_Chat.state.defaultDisabled && !currentId))) {
      return (
        <div className="chat-input-container">
          <div className="chat-input text-muted">
            <div className="w-100 text-center">
              <i className="mdi mdi-alert-circle-outline mr-1" />
              {$L('智能体已禁用，不能继续对话')}
            </div>
          </div>
        </div>
      )
    }

    const current = _Chat.getCurrentAgent()
    const allSkills = (_Chat.state.skills || []).filter((s) => rb.isAdminUser || !/管理员|admin/i.test(`${s.name || ''} ${s.description || ''}`))
    const agentSkills = current && current.skills
    const skills = Array.isArray(agentSkills) ? allSkills.filter((s) => agentSkills.some((n) => String(n).toLowerCase() === String(s.name).toLowerCase())) : allSkills
    return (
      <div className="chat-input-container">
        <div
          className={`chat-input flex-column ${this.state.active && 'active'}`}
          onClick={(e) => {
            if (e.target.closest('button, a, .chat-input-attach, .dropdown-menu')) return
            if (this._$editable && !this._$editable.contains(e.target)) this._$editable.focus()
          }}>
          <div className="chat-input-input">
            <div className="chat-input-attach">
              {this.state.activeSkill && <Attach key={`skill-${this.state.activeSkill}`} skill={this.state.activeSkill} _ChatInput={this} id={`skill-${this.state.activeSkill}`} />}
              {this.state.attach && this.state.attach.length > 0 && (
                <RF>
                  {this.state.attach.map((item, idx) => {
                    return <Attach {...item} _ChatInput={this} key={idx} />
                  })}
                </RF>
              )}
            </div>
            <div
              contentEditable
              suppressContentEditableWarning
              className="chat-input-editable"
              onInput={(e) => this.setState({ content: e.target.innerText })}
              onPaste={(e) => {
                const cdata = e.clipboardData || window.clipboardData
                if (cdata && cdata.files && cdata.files.length > 0) {
                  $stopEvent(e, true)
                  this._pasteUpload(cdata.files)
                  return
                }
                e.preventDefault()
                const text = cdata.getData('text/plain')
                document.execCommand('insertText', false, text)
              }}
              onKeyDown={(e) => {
                if (e.keyCode === 13 && !e.shiftKey) {
                  $stopEvent(e, true)
                  this.hanldeSend()
                }
              }}
              onBlur={() => this.setState({ active: false })}
              onFocus={() => this.setState({ active: true })}
              data-placeholder={$L('输入问题')}
              ref={(c) => (this._$editable = c)}
            />
          </div>
          <div className="chat-input-action">
            <span className="ml-auto">
              {_Chat.agentFeature('allowSkill') && (
                <span className="dropup">
                  <button type="button" className="btn btn-sm" data-toggle="dropdown" disabled={this.state.postState !== 0} title={$L('技能')}>
                    <i className="mdi mdi-flash-outline down-2" />
                  </button>
                  <div className="dropdown-menu auto-scroller dropdown-menu-right" style={{ maxWidth: 250 }}>
                    {skills.map((s, idx) => (
                      <a
                        key={idx}
                        className="dropdown-item"
                        onClick={() => {
                          this.setState({ activeSkill: s.name })
                        }}
                        title={s.description || ''}>
                        {s.name}
                        {s.description && (
                          <div className="text-muted fs-sm text-ellipsis" style={{ lineHeight: 1, marginTop: 3 }}>
                            {s.description}
                          </div>
                        )}
                      </a>
                    ))}
                    {skills.length === 0 && <div className="dropdown-item text-muted text-italic">{$L('暂无技能')}</div>}
                  </div>
                </span>
              )}
              {_Chat.agentFeature('allowUpload') && (
                <span className="dropup">
                  <button type="button" className="btn btn-sm" data-toggle="dropdown" disabled={this.state.postState !== 0} title={$L('数据')}>
                    <i className="mdi mdi-attachment-plus" />
                  </button>
                  <div className="dropdown-menu dropdown-menu-right">
                    <a className="dropdown-item" onClick={() => this.attachFile()}>
                      {$L('选择文件')}
                    </a>
                    <a className="dropdown-item" onClick={() => this.attachRecord()}>
                      {$L('选择记录')}
                    </a>
                    {window.attachAibotPageData && (
                      <a className="dropdown-item" onClick={() => this.attachPageData()}>
                        {$L('选择当前页数据')}
                      </a>
                    )}
                  </div>
                </span>
              )}
              <button
                type="button"
                className="btn btn-sm ml-1"
                title={this.state.postState === 0 ? $L('发送') : this.state.postState === 2 ? $L('中断中') : $L('停止')}
                disabled={this.state.postState === 2 || (this.state.postState === 0 && $empty(this.state.content) && this.state.attach.length === 0 && !this.state.activeSkill)}
                onClick={() => {
                  if (this.state.postState === 0) this.hanldeSend()
                  else if (this.state.postState === 1) this.handleCancel()
                }}>
                <i className={this.state.postState === 0 ? 'mdi mdi-arrow-up' : this.state.postState === 2 ? 'mdi mdi-spin mdi-loading' : 'mdi mdi-stop'} />
              </button>
            </span>
          </div>
          <input ref={(c) => (this._$file = c)} type="file" className="inputfile" data-maxsize="20971520" multiple />
        </div>
      </div>
    )
  }

  hanldeSend() {
    if (this.state.postState !== 0) return

    const _Chat = this.props._Chat
    if (_Chat.state.viewing) return
    if (Array.isArray(_Chat.state.agents) && _Chat.state.agents.length === 0 && !_Chat.state.agentId) return

    // 无文字但有附件（文件/记录等）或技能时允许发送
    if ($empty(this.state.content) && this.state.attach.length === 0 && !this.state.activeSkill) return

    const content = this.state.content.trim()

    // /new /ref
    const m = content.match(/^\/(new|ref)(?:\s+([\s\S]*))?$/)
    const cmd = m ? m[1] : null
    const remaining = m ? m[2] || '' : content

    // eslint-disable-next-line no-undef
    if (cmd) $showFireworks(_Chat._$chat)

    let attach = this.state.attach

    const refChatid = cmd === 'ref' ? _Chat.state.chatid : null
    if (refChatid) attach = [...attach, { refChat: refChatid, id: $random('attach-', true) }]
    if (attach.length > 20) {
      attach = attach.slice(0, 20)
      RbHighbar.create($L('一次最多引用 20 项内容，其余项已忽略'))
    }

    if (cmd === 'new' || cmd === 'ref') {
      if (remaining || refChatid) {
        _Chat._preset = { content: remaining, attach, skill: this.state.activeSkill, autoSend: !!remaining }
      }
      _Chat.initChat()
      this.reset()
      return
    }

    const data = {
      role: 'user',
      content: remaining,
      attach: attach,
      skill: _Chat.agentFeature('allowSkill') ? this.state.activeSkill : null,
      sendTime: Date.now(),
    }

    const onDone = () => {
      this.setState({ postState: 0 })
    }

    _Chat && (_Chat.props.sendMode === 'post' ? _Chat.send(data, onDone) : _Chat.sendStream(data, onDone))

    this.reset()
    this.setState({ postState: 1 })
  }

  handleCancel() {
    this.setState({ postState: 2 })
    if (__streamController) {
      __streamController.abort()
      __streamController = null
    }
    const _Chat = this.props._Chat
    const chatid = _Chat.state.chatid
    if (chatid) {
      $.post(`/aibot2/post/chat-stream-stop?chatid=${chatid}`)
    }

    // 兜底：post 模式/轮询态没有可中断的前端流时，1.2s 后恢复输入状态，避免一直停在"中断中"
    this._cancelFallback && clearTimeout(this._cancelFallback)
    this._cancelFallback = setTimeout(() => {
      this._cancelFallback = null
      if (this.state.postState !== 2) return
      this.setState({ postState: 0 })
      if (typeof _Chat._notifyPending === 'function') _Chat._notifyPending({ type: '_done' })
      _Chat._stopPendingPoll()
    }, 1200)
  }

  componentWillUnmount() {
    this._cancelFallback && clearTimeout(this._cancelFallback)
  }

  reset(autoFocus) {
    if (this._$editable) this._$editable.innerHTML = ''
    this.setState({ content: '', attach: [], postState: 0, activeSkill: null }, () => {
      if (autoFocus) this.focus()
    })
  }

  focus() {
    this._$editable && $focus2End(this._$editable)
  }

  val(value) {
    if (value === undefined) return this._$editable ? this._$editable.innerText : this.state.content || ''
    if (this._$editable) this._$editable.innerText = value
    this.setState({ content: value })
  }

  applyPreset(preset) {
    if (preset.content && this._$editable) {
      this._$editable.innerText = preset.content
    }
    this.setState({ content: preset.content || '', attach: preset.attach || [], activeSkill: preset.skill || null }, () => {
      if (preset.autoSend && this.state.content) this.hanldeSend()
    })
  }

  removeAttach(id) {
    if (id && id.startsWith('skill-')) {
      this.setState({ activeSkill: null })
    } else {
      const attach = this.state.attach.filter((item) => item.id !== id)
      this.setState({ attach })
    }
  }

  componentDidMount() {
    $multipleUploader(this._$file, (res) => {
      const attach = [...this.state.attach, { file: res.key, id: $random('attach-', true) }]
      this.setState({ attach })
    })
  }

  attachFile() {
    if (!this.props._Chat.agentFeature('allowUpload')) return
    this._$file.click()
  }

  _pasteUpload(files) {
    if (!this.props._Chat.agentFeature('allowUpload')) return
    if (typeof DataTransfer === 'undefined') return
    const dt = new DataTransfer()
    for (let i = 0; i < files.length; i++) {
      let file = files[i]
      if (!file.name || /^image\.(png|jpe?g|gif|bmp|webp)$/i.test(file.name)) {
        const ext = (file.name || 'image.png').split('.').pop() || 'png'
        file = new File([file], `screenshot-${$random()}.${ext}`, { type: file.type })
      }
      dt.items.add(file)
    }
    this._$file.files = dt.files
    $(this._$file).trigger('change')
  }

  attachRecord() {
    if (!this.props._Chat.agentFeature('allowUpload')) return
    const ps = {
      onConfirm: (v) => {
        let attach = [...this.state.attach]
        if (typeof v === 'object') {
          v.forEach((id) => {
            attach.push({ record: id, id: $random('attach-', true) })
          })
        } else {
          attach.push({ record: v, id: $random('attach-', true) })
        }
        this.setState({ attach })
      },
      allowMultiple: true,
      allowEntities: window.__LAB_AIALLOWENTITIES435 || null,
      allowBizz: false,
    }
    renderRbcomp(<RecordSelectorModal2 {...ps} />)
  }

  attachPageData() {
    if (typeof window.attachAibotPageData === 'function') {
      window.attachAibotPageData((data) => {
        const attach = [...this.state.attach, { ...data, id: $random('attach-', true) }]
        this.setState({ attach })
      })
    } else {
      RbHighbar.createl('当前页没有可使用数据')
    }
  }
}

// 新会话欢迎页，仅由 props 驱动，主窗口与公开发布页共用
class ChatWelcome extends React.Component {
  render() {
    const agents = this.props.agents || []
    const agentId = this.props.agentId || null
    const suggests = this.props.suggestions || []
    return (
      <div className="chat-welcome">
        <div className="welcome-logo">
          <img src={`${rb.baseUrl}/assets/img/rex-logo-outline-512x512.png`} alt="AI" />
        </div>
        {!$empty(this.props.welcome) && <p className="welcome-line">{this.props.welcome}</p>}
        {agents.length > 1 && (
          <ul className="nav nav-tabs nav-tabs-segment welcome-agents">
            {agents.map((a) => {
              const active = (a.id || null) === agentId
              return (
                <li className="nav-item" key={a.id || 'default'}>
                  <a className={`nav-link ${active ? 'active' : ''}`} onClick={() => this._switchAgent(a.id)}>
                    <i className={`icon mdi ${a.icon || 'mdi-shimmer'} ${active ? 'ai-color' : ''}`} />
                    {a.name}
                  </a>
                </li>
              )
            })}
          </ul>
        )}
        {suggests.length > 0 && (
          <div className="chat-suggest">
            <div className="welcome-suggest-label">{$L('试试这样说')}</div>
            <div className="welcome-suggest-list">
              {suggests.map((q, idx) => (
                <a className="badge" key={idx} onClick={() => this.props.onSuggest && this.props.onSuggest(q)}>
                  <i className="mdi mdi-chat-plus-outline mr-1" />
                  {q}
                </a>
              ))}
            </div>
          </div>
        )}
      </div>
    )
  }

  _switchAgent(agentId) {
    if (typeof this.props.onSwitchAgent === 'function') this.props.onSwitchAgent(agentId)
  }
}

class ChatMessages extends React.Component {
  constructor(props) {
    super(props)
    this._welcomeMsg = null
    this.state = {
      messages: [],
      suggestQuestions: null,
    }
  }

  render() {
    const welcome = this._welcomeMessage()
    // 欢迎消息只在欢迎页展示，不再作为普通气泡出现在消息列表
    const messages = this._welcomeMsg ? this.state.messages.filter((m) => m !== this._welcomeMsg) : this.state.messages
    return (
      <RbScroller
        className={`chat-messages ${welcome ? 'chat-welcome-show' : ''}`}
        ref={(c) => (this._Scroller = c)}
        overlay={
          <a className="chat-scroll-fab" ref={(c) => (this._$scrollFab = c)} onClick={() => this._scrollFabClick()}>
            <i className="mdi mdi-chevron-down" />
          </a>
        }>
        {welcome && (
          <ChatWelcome
            welcome={welcome.content}
            suggestions={this.state.suggestQuestions || []}
            agents={this.props.agents}
            agentId={this.props.agentId}
            onSuggest={(q) => this._handleSuggestClick(q)}
            onSwitchAgent={(agentId) => this.props._Chat.switchAgent && this.props._Chat.switchAgent(agentId)}
          />
        )}
        {messages.map((item, idx) => {
          return <ChatMessage {...item} key={idx} _ChatMessages={this} agentIcon={this.props.agentIcon} />
        })}
      </RbScroller>
    )
  }

  _welcomeMessage() {
    return this._welcomeMsg && !this._hasUserMessage() ? this._welcomeMsg : null
  }

  _hasUserMessage() {
    return this.state.messages.some((m) => m.role === 'user')
  }

  _handleSuggestClick(question) {
    const _Chat = this.props._Chat
    const _ChatInput = _Chat._ChatInput
    if (!_ChatInput || _ChatInput.state.postState !== 0) return
    _ChatInput.setState({ content: question }, () => {
      _ChatInput.hanldeSend()
    })
  }

  appendMessage(data) {
    this.setMessages([...this.state.messages, data])
  }

  setMessages(messages, forceScroll, suggestQuestions) {
    // 记录欢迎消息（新会话仅一条 AI 消息），用于渲染欢迎页并从消息列表隐藏
    if (messages && messages.length === 0) this._welcomeMsg = null
    else if (messages && messages.length === 1 && !messages.some((m) => m.role === 'user')) {
      if (messages[0].role === 'ai' || messages[0].role === 'assistant') this._welcomeMsg = messages[0]
    }
    // 消息整体被替换（如加载失败）时丢弃失效的欢迎消息
    if (this._welcomeMsg && messages && messages.indexOf(this._welcomeMsg) === -1) this._welcomeMsg = null

    // 历史错误消息由 error 字段渲染为红色（与实时错误提示一致）
    if (messages) {
      messages = messages.map((m) => {
        if (m.error) return { ...m, content: null }
        return m
      })
    }

    const state = { messages: messages }
    if (suggestQuestions !== undefined) state.suggestQuestions = suggestQuestions

    this.setState(state, () => {
      this.scrollToBottom(forceScroll)
    })
  }

  componentDidMount() {
    let _lastScroll = 0
    const self = this

    this._$messages = this._Scroller.viewport()
    const $ms = $(this._$messages)

    $ms.on('scroll', function () {
      let currentScroll = $(this).scrollTop()
      if (_lastScroll - currentScroll > 20) {
        __evt_ScrollToBottomStop = true
      } else {
        if (__evt_ScrollToBottomStop) {
          let isAtBottom = $ms.scrollTop() + $ms.innerHeight() >= $ms[0].scrollHeight - 10
          if (isAtBottom) __evt_ScrollToBottomStop = false
        }
      }
      _lastScroll = currentScroll

      self._updateScrollFab()
    })
  }

  _updateScrollFab() {
    if (!this._$scrollFab || !this._$messages) return
    const $ms = $(this._$messages)
    const currentScroll = $ms.scrollTop()
    const shouldShow = currentScroll + $ms.innerHeight() < $ms[0].scrollHeight - 150 && $ms[0].scrollHeight > $ms.innerHeight() + 20
    $(this._$scrollFab).toggleClass('show', shouldShow)
  }

  _scrollFabClick() {
    __evt_ScrollToBottomStop = false
    $(this._$messages).animate({ scrollTop: $(this._$messages)[0].scrollHeight }, 300)
  }

  scrollToBottom(forceScroll) {
    if (forceScroll) {
      __evt_ScrollToBottomStop = false
    }

    const FN = () => {
      this._Scroller && this._Scroller.update(true)
      if (!__evt_ScrollToBottomStop) {
        const $el = $(this._$messages)
        $el.scrollTop($el[0].scrollHeight + 20)
      }
      this._updateScrollFab()
    }

    this._scrollToBottomCalls = this._scrollToBottomCalls || 0
    if (this._scrollToBottomCalls++ >= 20) {
      this._scrollToBottomCalls = 0
      FN()
    }

    $setTimeout(FN, 50, 'chat-scrollToBottom')
  }
}

class ChatMessage extends React.Component {
  constructor(props) {
    super(props)
    this.state = {
      ...props,
      waitResp: props.sendResp ? 1 : 0,
      reasoningOpen: !!props.sendResp,
      stallHint: null,
      cards: props.cards || [],
    }
  }

  componentDidMount() {
    const sendResp = this.props.sendResp
    sendResp &&
      sendResp((data) => {
        // 消息已被卸载（切换会话/清空）后忽略迟到的流数据
        if (this._unmounted) return
        data = data || {}
        if (data.type === '_done') {
          // 输出完成后自动收起思考过程
          this._clearStallTimers()
          this.setState({ waitResp: -1, reasoningOpen: false, toolHint: null, stallHint: null })
          return
        }
        if (data.error) {
          this._clearStallTimers()
          const msg = typeof data.error === 'string' ? data.error : (data.error && data.error.message) || $L('请求错误')
          this.setState({ error: msg, waitResp: 0, toolHint: null, stallHint: null })
          return
        }

        if (data.type === '_chatid') {
          const _Chat = this.props._ChatMessages.props._Chat
          _Chat.setState({ chatid: data.content })
          _Chat._ChatSidebar.setState({ current: data.content })
          return
        }

        if (data.type === '_images') {
          try {
            this.setState({ images: JSON.parse(data.content) })
          } catch (e) {
            console.error('Invalid chat images', e)
          }
          return
        }

        if (data.images) this.setState({ images: data.images })
        if (data.cards) this.setState({ cards: data.cards })

        // 工具调用产出的结构化卡片
        if (data.type === '_card') {
          try {
            this.setState({ cards: [...(this.state.cards || []), JSON.parse(data.content)] })
          } catch (e) {
            console.error('Invalid chat card', e)
          }
          return
        }

        // 工具执行中的进度提示，收到正文或思考内容后清除
        if (data.type === '_tool') {
          if (!data.content) {
            // 工具执行结束，清除残留提示并恢复等待提示
            this._clearStallTimers()
            this.setState({ toolHint: null, waitResp: 1, stallHint: null })
            this._startStallWatch()
            return
          }
          // waitResp 置 0 隐藏初始空转圈，避免与状态条重复
          this._clearStallTimers()
          this.setState({ toolHint: data.content, waitResp: 0, stallHint: null })
          return
        }

        if (data.content) {
          if (data.type === '_reasoning') {
            data.reasoning = (this.state.reasoning || '') + data.content
            delete data.content
            this.setState({ ...data, waitResp: 2, toolHint: null, stallHint: null })
            this._startStallWatch()
          } else {
            data.content = (this.state.content || '') + data.content
            this.setState({ ...data, waitResp: 0, toolHint: null, stallHint: null })
            this._startStallWatch()
          }
        }
      })

    if (this.state.waitResp === 1 && !this.props.pending) {
      this._startStallWatch()
    }
  }

  _clearStallTimers() {
    if (this._stallTimer) {
      clearTimeout(this._stallTimer)
      this._stallTimer = null
    }
    if (this._stallInterval) {
      clearInterval(this._stallInterval)
      this._stallInterval = null
    }
  }

  _startStallWatch() {
    this._clearStallTimers()
    this._stallTimer = setTimeout(() => {
      const idx = Math.floor(Math.random() * STALL_HINTS_INIT.length)
      this.setState({ stallHint: $L(STALL_HINTS_INIT[idx]) })
    }, STALL_HINT_DELAY)
  }

  componentWillUnmount() {
    this._unmounted = true
    this._clearStallTimers()
  }

  componentDidUpdate(props, prevState) {
    // 占位消息被真实消息替换（sendResp 消失），同步 state
    if (props.sendResp && !this.props.sendResp) {
      this._clearStallTimers()
      this.setState({
        content: this.props.content,
        reasoning: this.props.reasoning,
        error: this.props.error,
        images: this.props.images !== undefined ? this.props.images : this.state.images,
        cards: this.props.cards || this.state.cards || [],
        waitResp: 0,
        reasoningOpen: false,
        toolHint: null,
        stallHint: null,
      })
      return
    }

    const contentChanged = prevState.content !== this.state.content || prevState.reasoning !== this.state.reasoning || prevState.error !== this.state.error
    if (contentChanged) this.props._ChatMessages.scrollToBottom()
  }

  renderImages() {
    const images = (this.state.images || []).filter((image) => image.key)
    if (images.length === 0) return null

    return (
      <div className="msg-images">
        {images.map((image, idx) => {
          const imageUrl = `${rb.baseUrl}/filex/img/${image.key}`
          const thumbUrl = `${imageUrl}${image.key.includes('?') ? '&' : '?'}imageView2/2/w/300/interlace/1/q/90`
          return (
            <a
              className="msg-image"
              key={idx}
              href={imageUrl}
              target="_blank"
              rel="noopener noreferrer"
              title={image.name || null}
              onClick={(e) => {
                e.preventDefault()
                RbPreview.create(
                  images.map((item) => item.key),
                  idx,
                  null,
                  true, // noShare
                )
              }}>
              <img src={thumbUrl} alt={image.name || $L('图片')} />
            </a>
          )
        })}
      </div>
    )
  }

  _feedbackable() {
    const chatid = this.props._ChatMessages.props._Chat.state.chatid
    return chatid && (!this.props.sendResp || this.state.waitResp === -1)
  }

  _feedback(type) {
    if (this.state.feedback) return
    const chatid = this.props._ChatMessages.props._Chat.state.chatid

    if (type === 'dislike') {
      renderRbcomp(<DlgFeedbackInput onConfirm={(comment) => this._submitFeedback(type, chatid, comment)} />)
    } else {
      this._submitFeedback(type, chatid, '')
    }
  }

  _submitFeedback(type, chatid, comment) {
    const _Chat = this.props._ChatMessages.props._Chat
    let url = `/aibot2/post/chat-feedback?chatid=${chatid}&type=${type}&comment=${encodeURIComponent(comment)}`
    if (_Chat._vkey) {
      url = `/aibot/pub/${_Chat.props.agentId}/chat-feedback?chatid=${chatid}&vkey=${_Chat._vkey}&type=${type}&comment=${encodeURIComponent(comment)}`
    }
    $.post(url, () => {
      this.setState({ feedback: type })
    })
  }

  render() {
    let c = null
    if (this.props.role === 'user') c = this.renderUser()
    else if (this.props.role === 'assistant' || this.props.role === 'ai') c = this.renderAi()
    else if (this.props.role === 'system') c = this.renderSystem()
    else c = this.renderError()

    return (
      <div className="chat-message" ref={(c) => (this._$message = c)}>
        {c}
        <div className="msg-action">
          {this.props.role === 'user' && this.state.sendTime && (
            <span className="fs-12 text-muted mr-1">
              <DateShow date={moment(Number(this.state.sendTime)).format('YYYY-MM-DD HH:mm:ss')} showOrigin />
            </span>
          )}
          {this._feedbackable() && (
            <RF>
              <a title={$L('复制')} onClick={(e) => $clipboard2(e.currentTarget, this.state.error || this.state.content || '')}>
                <i className="icon mdi mdi-content-copy" />
              </a>
              {(this.props.role === 'assistant' || this.props.role === 'ai') && (
                <RF>
                  <a title={$L('有帮助')} onClick={() => this._feedback('like')} className={this.state.feedback === 'like' ? 'text-primary' : this.state.feedback ? 'text-disabled' : ''}>
                    <i className="icon mdi mdi-thumb-up-outline fs-15" />
                  </a>
                  <a title={$L('没帮助')} onClick={() => this._feedback('dislike')} className={this.state.feedback === 'dislike' ? 'text-primary' : this.state.feedback ? 'text-disabled' : ''}>
                    <i className="icon mdi mdi-thumb-down-outline fs-15" />
                  </a>
                </RF>
              )}
              {(this.props.role === 'assistant' || this.props.role === 'ai') && rb.fileSharable && rb.currentUser && (
                <a
                  title={$L('分享')}
                  onClick={() => {
                    const chatid = this.props._ChatMessages.props._Chat.state.chatid
                    // eslint-disable-next-line react/jsx-no-undef
                    renderRbcomp(<FileShare file={chatid} title={$L('分享会话')} />)
                  }}>
                  <i className="icon zmdi zmdi-share fs-15" />
                </a>
              )}
            </RF>
          )}
        </div>
      </div>
    )
  }

  renderUser() {
    return (
      <div className="msg-user">
        {!$empty(this.state.content) && (
          <div className="msg-content">
            <RichContent content={this.state.content} md={false} />
          </div>
        )}
        {this.state.skill && (
          <div className="msg-attach">
            <Attach skill={this.state.skill} _chatid={this.props._chatid} />
          </div>
        )}
        {this.state.attach && (
          <div className="msg-attach">
            {this.state.attach.map((item, idx) => {
              return <Attach {...item} _chatid={this.props._chatid} key={idx} />
            })}
          </div>
        )}
      </div>
    )
  }

  renderAi() {
    const ready = !this.props.sendResp || this.state.waitResp === -1
    const thinking = this.state.waitResp === 2
    return (
      <div className="msg-ai">
        <div className="avatar">
          {this.props.agentIcon ? (
            <span className="agent-avatar">
              <i className={`icon mdi ai-color ${this.props.agentIcon}`} />
            </span>
          ) : (
            <img src={`${rb.baseUrl}/assets/img/rex-logo-filled-512x512.png`} alt="AI" />
          )}
        </div>
        <div className="msg-content">
          {this.state.waitResp === 1 && this.props.pending && (
            <div className="reasoning">
              <div className="reasoning-toggle cursor-default">
                <i className="mdi-spin mdi mdi-loading" style={{ marginLeft: 3, marginRight: 5 }} />
                <span>{$L('回答中...')}</span>
              </div>
            </div>
          )}
          {this.state.waitResp === 1 && !this.props.pending && !this.state.stallHint && (
            <div className="wait-resp">
              <i className="mdi-spin mdi mdi-loading fs-20" />
            </div>
          )}
          {this.state.reasoning && (
            <div className="reasoning">
              <div className="reasoning-toggle hover-opacity" onClick={() => this.setState({ reasoningOpen: !this.state.reasoningOpen })}>
                <i className={`fs-17 mdi mdi-chevron-${this.state.reasoningOpen ? 'down' : 'right'}`} />
                {thinking && <i className="mdi-spin mdi mdi-loading" style={{ marginLeft: 3, marginRight: 5 }} />}
                <span>{thinking ? $L('思考中...') : $L('思考过程')}</span>
              </div>
              {this.state.reasoningOpen && (
                <div className="reasoning-body">
                  <RichContent content={this.state.reasoning} ready={ready} md={ready ? undefined : false} noRich />
                </div>
              )}
            </div>
          )}
          {this.state.toolHint && (
            <div className="reasoning">
              <div className="reasoning-toggle cursor-default">
                <i className="mdi-spin mdi mdi-loading" style={{ marginLeft: 3, marginRight: 5 }} />
                <span>{this.state.toolHint}</span>
              </div>
            </div>
          )}
          {this.state.stallHint && this.state.waitResp !== -1 && !this.state.toolHint && (
            <div className="reasoning">
              <div className="reasoning-toggle cursor-default">
                <i className="mdi-spin mdi mdi-loading" style={{ marginLeft: 3, marginRight: 5 }} />
                <span>{this.state.stallHint}</span>
              </div>
            </div>
          )}
          <RichContent content={this.state.content} ready={ready} />
          {this.renderCards(ready)}
          {this.renderImages()}
          {this.state.error && (
            <div className="msg-text">
              <span className="text-danger">
                <i className="mdi mdi-alert-circle-outline fs-14 down-1 mr-1" />
                {this.state.error}
              </span>
            </div>
          )}
        </div>
      </div>
    )
  }

  renderSystem() {
    return null
  }

  // 工具调用产出的结构化结果卡片
  renderCards(ready) {
    const cards = this.state.cards || []
    if (cards.length === 0) return null

    return (
      <div className="msg-toolcards">
        {cards.map((card, idx) => (
          <ToolCard card={card} key={idx} disabled={!ready} onAction={(text) => this._quickSend(text)} />
        ))}
      </div>
    )
  }

  _quickSend(text) {
    const _Chat = this.props._ChatMessages && this.props._ChatMessages.props._Chat
    _Chat && _Chat.sendText(text)
  }

  renderError() {
    return (
      <div className="msg-error">
        <div className="msg-content">{this.state.error || 'UNKNOW ERROR'}</div>
      </div>
    )
  }
}

// 工具调用结构化结果卡片
class ToolCard extends React.Component {
  render() {
    const card = this.props.card || {}
    if (card.type === 'records') return this.renderRecords(card)
    if (card.type === 'recordAction') return this.renderRecordAction(card)
    return null
  }

  renderRecordLink(id, text) {
    return (
      <a href={`${rb.baseUrl}/app/redirect?id=${id}&type=newtab`} target="_blank" rel="noopener noreferrer">
        {text}
      </a>
    )
  }

  renderRecords(card) {
    const columns = card.columns || []
    const rows = card.rows || []
    // 其余列按百分比定宽，名称列占剩余宽度
    const widths = { approvalState: '16%', owningUser: '20%', modifiedOn: '26%' }
    return (
      <div className="msg-card">
        <div className="msg-card-head">
          <span className="msg-card-title">
            <i className="mdi mdi-table" /> {card.entityLabel || card.entity || $L('查询结果')}
            {card.total > 0 ? ` · ${$L('共 %s 条', card.total)}` : ''}
          </span>
        </div>
        <div className="msg-card-body">
          <table className="table table-sm mb-0">
            <thead>
              <tr>
                {columns.map((c) => (
                  <th key={c.key} style={widths[c.key] ? { width: widths[c.key] } : null}>
                    {c.label}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map((row, idx) => (
                <tr key={idx}>
                  {columns.map((c, cidx) => {
                    const raw = (row.cells || {})[c.key]
                    const text = c.key === 'modifiedOn' && raw ? $shortDate(raw) || raw : raw
                    return (
                      <td key={c.key} title={text || null}>
                        {cidx === 0 && row.id ? this.renderRecordLink(row.id, text || row.id) : text}
                      </td>
                    )
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    )
  }

  renderRecordAction(card) {
    const title = card.action === 'updated' ? $L('已更新记录') : $L('已新建记录')
    return (
      <div className="msg-card">
        <div className="msg-card-head">
          <span className="msg-card-title">
            <i className="mdi mdi-check-circle-outline" /> {title}
            {card.name ? ` · ${card.name}` : ''}
          </span>
          {card.id && <span className="msg-card-extra">{this.renderRecordLink(card.id, $L('查看记录'))}</span>}
        </div>
      </div>
    )
  }
}

// 富内容渲染组件
class RichContent extends React.Component {
  render() {
    const { content, md } = this.props
    if (!content) return null
    if (md === false) return <div className="msg-text msg-plaintext">{content}</div>

    return (
      <div className="msg-text" ref={(c) => (this._$el = c)}>
        <span className="markdown-body" dangerouslySetInnerHTML={{ __html: _chatMarked.parse(FixMd.fix(content)) }}></span>
      </div>
    )
  }

  componentDidMount() {
    this._renderRich()
  }

  componentDidUpdate(prev) {
    if (prev.content !== this.props.content || prev.ready !== this.props.ready) this._renderRich()
  }

  componentWillUnmount() {
    this._dispose()
  }

  _renderRich() {
    const $el = this._$el && $(this._$el)
    if (!$el || this.props.md === false || this.props.noRich) return

    const ready = this.props.ready !== false
    if (!this._rnd) this._rnd = $random('rc-', true)

    if ($el.find('.echarts-to-render:not(.echarts-rendered)').length) {
      $setTimeout(() => this._renderEcharts($el, ready), 100, 'render-echarts-' + this._rnd)
    }
    if (ready && $el.find('.mermaid-to-render').length) {
      $setTimeout(() => this._renderMermaid($el), 100, 'render-html-' + this._rnd)
    }
    if (ready && $el.find('.html-to-render:not(.html-rendered)').length) {
      $setTimeout(() => this._renderHtml($el), 100, 'render-html-' + this._rnd)
    }
  }

  _renderMermaid($el) {
    const self = this
    $useMermaid(() => {
      const checks = []
      $el.find('.mermaid-to-render').each(function () {
        const $node = $(this)
        checks.push(
          Promise.resolve()
            .then(() => mermaid.parse($node.text(), { suppressErrors: true }))
            .catch(() => false)
            .then((ok) => {
              if (!ok) self._fallbackSource($node, 'mermaid')
            }),
        )
      })
      Promise.all(checks).then(() => {
        $renderMermaid($el)
        $setTimeout(
          () => {
            $el.find('.mermaid:not(.has-fs-btn)').each(function () {
              self._attachActionBtns($(this))
            })
          },
          300,
          'mermaid-fs-btn',
        )
      })
    })
  }

  _renderHtml($container) {
    const $nodes = $container.find('.html-to-render:not(.html-rendered)')
    if (!$nodes.length) return
    const self = this
    $nodes.each(function () {
      const $node = $(this)
      $node.addClass('html-rendered')
      const html = $node.text()
      const $iframe = $('<iframe></iframe>').attr({ sandbox: 'allow-scripts' })
      $node.empty().append($iframe)
      $iframe[0].srcdoc = html
      self._attachActionBtns($node)
    })
  }

  _renderEcharts($container, done) {
    if (!$container || !$container.length) return
    if ($container.find('.echarts-to-render:not(.echarts-rendered)').length === 0) return

    const self = this
    $useEchart(() => {
      $container.find('.echarts-to-render:not(.echarts-rendered)').each(function () {
        const $node = $(this)
        let option
        try {
          option = JSON.parse($node.text())
        } catch (err) {
          if (done) {
            self._fallbackSource($node, 'echarts')
          } else {
            console.warn('ECharts option parse failed :', err)
          }
          return
        }

        $node.addClass('echarts-rendered').empty()
        try {
          const chart = echarts.init($node[0])
          option.color = RBCOLORS
          chart.setOption(option)
          $node.data('echarts-instance', chart)
          self._attachActionBtns($node)
        } catch (err) {
          console.error('ECharts render error :', err)
          $node.removeClass('echarts-rendered')
        }
      })
    })
  }

  _attachActionBtns($node) {
    if (!$node || !$node.length || $node.hasClass('has-fs-btn')) return
    $node.addClass('has-fs-btn')
    const $btn = $('<a class="rich-fullscreen-btn"><i class="mdi mdi-fullscreen fs-17"></i></a>')
    $btn.attr('title', $L('全屏'))
    $node.append($btn)
    $btn.on('click', (e) => {
      $stopEvent(e, true)
      RbPreview.create($node)
    })

    const $dl = $('<a class="rich-download-btn"><i class="mdi mdi-download"></i></a>')
    $dl.attr('title', $L('下载'))
    $node.append($dl)
    $dl.on('click', (e) => {
      $stopEvent(e, true)
      this._downloadRich($node)
    })
  }

  _downloadRich($node) {
    const chart = $node.data('echarts-instance')
    if (chart) {
      const base64 = chart.getDataURL({ type: 'png', pixelRatio: 2, backgroundColor: '#fff' })
      const $a = document.createElement('a')
      $a.href = base64
      $a.download = '图表.png'
      $a.click()
      return
    }

    const svg = $node.find('svg')[0]
    if (svg) {
      const xml = new XMLSerializer().serializeToString(svg)
      const img = new Image()
      img.onload = () => {
        const rect = svg.getBoundingClientRect()
        const w = (rect.width || 800) * 4
        const h = (rect.height || 600) * 4
        const canvas = document.createElement('canvas')
        canvas.width = w
        canvas.height = h
        const ctx = canvas.getContext('2d')
        ctx.fillStyle = '#fff'
        ctx.fillRect(0, 0, w, h)
        ctx.drawImage(img, 0, 0, w, h)
        const $a = document.createElement('a')
        $a.href = canvas.toDataURL('image/png')
        $a.download = '图表.png'
        $a.click()
      }
      img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(xml)
      return
    }

    const iframe = $node.find('iframe')[0]
    if (iframe && iframe.srcdoc) {
      const blob = new Blob([iframe.srcdoc], { type: 'text/html' })
      const url = URL.createObjectURL(blob)
      const $a = document.createElement('a')
      $a.href = url
      $a.download = '网页.html'
      $a.click()
      URL.revokeObjectURL(url)
    }
  }

  _fallbackSource($node, lang) {
    const source = $node.text()
    $node.removeClass('echarts-to-render mermaid-to-render').empty()
    $('<pre></pre>')
      .append($('<code></code>').addClass(`language-${lang}`).text(source))
      .appendTo($node)
  }

  _dispose() {
    const $el = this._$el && $(this._$el)
    if (!$el || !$el.length) return
    $el.find('.echarts-rendered').each(function () {
      const chart = $(this).data('echarts-instance')
      if (chart && typeof chart.dispose === 'function') chart.dispose()
    })
  }
}

function fetchStream(url, data, onChunk, onDone) {
  const decoder = new TextDecoder('utf-8')
  const controller = new AbortController()
  __streamController = controller
  const signal = controller.signal

  let buffer = ''
  let idleTimer = null
  let finished = false
  const resetIdle = function () {
    if (idleTimer) clearTimeout(idleTimer)
    idleTimer = setTimeout(() => {
      idleTimer = null
      controller.abort()
      typeof onChunk === 'function' && onChunk({ error: $L('回答超时，请重试'), reconnectable: true })
      finish(false)
    }, STREAM_IDLE_TIMEOUT)
  }
  const finish = function (canceled) {
    if (finished) return
    finished = true
    if (idleTimer) {
      clearTimeout(idleTimer)
      idleTimer = null
    }
    if (__streamController === controller) __streamController = null
    typeof onDone === 'function' && onDone(null, canceled)
  }

  resetIdle()
  fetch(url, {
    signal: signal,
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(data),
  })
    .then((response) => {
      if (!response.ok) {
        return response.text().then((text) => {
          let msg = null
          try {
            const j = JSON.parse(text)
            msg = j.error_msg || j.error || null
          } catch (e) {
            // 非 JSON 错误响应（如网关页面），使用通用提示
          }
          if (!msg) msg = `${$L('请求错误')} (${response.status})`
          typeof onChunk === 'function' && onChunk({ error: String(msg) })
          finish(false)
        })
      }

      const reader = response.body.getReader()
      resetIdle()
      function readChunk() {
        return reader.read().then(({ done, value }) => {
          if (done) {
            finish(false)
            return
          }

          resetIdle()
          buffer += decoder.decode(value, { stream: true })
          const parts = buffer.split('\n\n')
          buffer = parts.pop()

          parts.forEach((part) => {
            part.split('\n').forEach((line) => {
              if (line.startsWith('data:')) {
                const c = line.slice(5).trim()
                if (!c) return
                let parsed
                try {
                  parsed = JSON.parse(c)
                } catch (e) {
                  console.warn('Invalid stream chunk', c)
                  return
                }
                typeof onChunk === 'function' && onChunk(parsed)
              }
            })
          })
          return readChunk()
        })
      }

      return readChunk()
    })
    .catch((err) => {
      // 用户主动中断（切换会话/停止）时静默收尾
      if (signal.aborted) {
        finish(true)
        return
      }
      console.error('Error on stream :', err)
      typeof onChunk === 'function' && onChunk({ error: err && err.message ? String(err.message) : String(err), reconnectable: true })
      finish(false)
    })
}

// ~~

class ChatSidebar extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props, list: [], expandAll: false }
    // 移动端通过 iframe 嵌入（frame=1）
    this._frame1 = ~~$urlp('frame') === 1
    try {
      this._seen = JSON.parse($storage.get('__AiBotChatSeen') || '{}') || {}
    } catch (e) {
      this._seen = {}
    }
  }

  componentDidMount() {
    this._loadChatList()

    // 移动端会话操作菜单会被滚动容器裁剪，改为 fixed 定位
    if (this._frame1) {
      $(this._$el).on('shown.bs.dropdown', '.chat-list', (e) => this._relocateDropdown(e.target))
    }

    // 触屏下「…」默认隐藏，长按会话行弹出操作菜单
    $onLongPress(this._$el, '.chat-list ul > li > a', function () {
      const $li = $(this).parent()
      $li.addClass('lp-open')
      $li.find('> span > a[data-toggle="dropdown"]').trigger('click')
      $(document).one('hidden.bs.dropdown', () => $li.removeClass('lp-open'))
    })
  }

  // 菜单脱离滚动容器（.chat-list）裁剪，按触发图标位置重新定位
  _relocateDropdown(parentEl) {
    const $toggle = $(parentEl).find('[data-toggle="dropdown"]').first()
    const $menu = $toggle.siblings('.dropdown-menu').first()
    if (!$toggle.length || !$menu.length) return

    // 销毁 Popper（其边界是滚动容器，会压缩/裁剪菜单）
    const dropdown = $toggle.data('bs.dropdown')
    if (dropdown && dropdown._popper) {
      dropdown._popper.destroy()
      dropdown._popper = null
    }

    const rect = $toggle[0].getBoundingClientRect()
    const menuH = $menu.outerHeight()
    let top = rect.bottom + 4
    if (top + menuH > window.innerHeight - 4) top = Math.max(4, rect.top - menuH - 4)
    let left = rect.right - $menu.outerWidth()
    if (left < 4) left = 4
    $menu.css({ position: 'fixed', top, left, right: 'auto', bottom: 'auto', transform: 'none' })
  }

  componentWillUnmount() {
    this._unmounted = true
    if (this._pollTimer) clearTimeout(this._pollTimer)
    this._pollTimer = null
  }

  componentDidUpdate(props, prevState) {
    if (prevState.current !== this.state.current && this.state.current) {
      // 非本人普通会话（系统会话、管理员查看他人/访客会话）时不持久化，避免下次打开加载别人的会话
      if (!this.props._Chat.state.viewing) {
        $storage.set('__AiBotLastChatId', this.state.current)
      }
    }
    if (prevState.list !== this.state.list || prevState.expandAll !== this.state.expandAll) {
      this._Scroller && this._Scroller.update(true)
    }
  }

  // 记录各会话最后查看的 modifiedOn
  _loadChatList(markSeenChatid) {
    $.get('/aibot2/post/chat-list', (res) => {
      if (this._unmounted) return

      const data = res.data || []

      const seen = {}
      data.forEach((g) => {
        g.items.forEach((item) => {
          const old = this._seen[item.chatid]
          seen[item.chatid] = old === undefined || item.chatid === this.state.current || item.chatid === markSeenChatid ? item.modifiedOn : old
        })
      })
      this._seen = seen
      $storage.set('__AiBotChatSeen', JSON.stringify(seen))

      this.setState({ list: data }, () => this._maybePoll())

      if (this.state.current) {
        const exists = data.some((g) => g.items.some((x) => x.chatid === this.state.current))
        // 非本人普通会话（系统会话、管理员查看他人/访客会话）时不重置（该会话不在自己的列表里）
        if (!exists && !this.props._Chat.state.viewing) {
          this.props._Chat.initChat()
          this.setState({ current: null })
        }
      }
    })
  }

  // 有回答中的会话时，每 5s 只查询这些会话
  _maybePoll() {
    if (this._unmounted) return

    const answering = []
    this.state.list.forEach((g) => {
      g.items.forEach((item) => {
        if (item.answering) answering.push(item.chatid)
      })
    })

    if (answering.length === 0) {
      if (this._pollTimer) clearTimeout(this._pollTimer)
      this._pollTimer = null
      return
    }
    if (this._pollTimer) return

    this._pollTimer = setTimeout(() => {
      this._pollTimer = null
      const params = answering.map((id) => 'chatid=' + id).join('&')
      $.get('/aibot2/post/chat-list?' + params, (res) => {
        const data = res.data || []
        let still = 0
        data.forEach((g) => {
          g.items.forEach((item) => {
            if (item.answering) still += 1
          })
        })
        // 有会话结束回答，刷新完整列表以显示状态与排序
        if (still < answering.length) this._loadChatList()
        else this._maybePoll()
      }).fail(() => this._maybePoll())
    }, 5000)
  }

  render() {
    return (
      <div className={`chat-sidebar ${this.state.show && 'show'}`} ref={(c) => (this._$el = c)}>
        <div className="chat-new">
          <a
            className="btn"
            onClick={() => {
              this.props._Chat.initChat()
              this.setState({ current: null })
              if (!this.props._Chat.props.standalone || window.innerWidth < 900) this.toggleShow(false)
            }}>
            <i className="mdi mdi-chat-plus-outline mr-1 icon" />
            {$L('新会话')}
          </a>
        </div>
        <RbScroller className="chat-list auto-scroller" ref={(c) => (this._Scroller = c)}>
          {this._renderGroupedList()}
        </RbScroller>
      </div>
    )
  }

  _renderGroupedList() {
    const list = (this.state.list || []).filter((g) => g.items && g.items.length > 0)
    if (list.length === 0) {
      return (
        <ul className="list-unstyled m-0">
          <li className="text-muted text-center fs-md m-3">{$L('暂无会话')}</li>
        </ul>
      )
    }

    const labels = { pinned: $L('置顶'), today: $L('今天'), recent3d: $L('近三天'), week: $L('近一周'), earlier: $L('更早') }
    let remain = this.state.expandAll ? Infinity : 20
    let hidden = 0
    const ret = list.map((g) => {
      const items = g.items.slice(0, remain)
      hidden += g.items.length - items.length
      remain -= items.length
      if (items.length === 0) return null
      return (
        <React.Fragment key={g.group}>
          <li className="chat-list-group fs-md">{labels[g.group] || g.group}</li>
          {items.map((item) => this._renderItem(item, g.group === 'pinned'))}
        </React.Fragment>
      )
    })

    return (
      <ul className="list-unstyled m-0">
        {ret}
        {(hidden > 0 || this.state.expandAll) && (
          <li>
            <a
              className="text-muted fs-12"
              role="button"
              tabIndex="0"
              onClick={() => {
                this.setState({ expandAll: !this.state.expandAll }, () => {
                  if (!this.state.expandAll && this._Scroller) this._Scroller.viewport().scrollTop = 0
                })
              }}>
              {this.state.expandAll ? $L('收起') : `${$L('显示更多')} (${hidden})`}
            </a>
          </li>
        )}
      </ul>
    )
  }

  _renderItem(item, isPinned) {
    const unseen = item.chatid !== this.state.current && item.modifiedOn > (this._seen[item.chatid] || 0)
    return (
      <li key={item.chatid} className={this.state.current === item.chatid ? 'active' : ''}>
        <a
          className="text-ellipsis"
          title={item.subject}
          href={`${rb.baseUrl}/aibot/chat#chatid=${item.chatid}`}
          onClick={(e) => {
            $stopEvent(e, true)
            this._seen[item.chatid] = item.modifiedOn
            $storage.set('__AiBotChatSeen', JSON.stringify(this._seen))
            this.props._Chat.initChat(item.chatid)
            this.setState({ current: item.chatid })
            if (!this.props._Chat.props.standalone || window.innerWidth < 900) this.toggleShow(false)
          }}>
          {isPinned && <i className="icon mdi mdi-pin mdi-rotate-45 mr-1 fs-14 down-1" />}
          {item.subject}
        </a>
        <span>
          {item.answering ? <i className="chat-item-loading mdi mdi-spin mdi-loading" /> : unseen ? <span className="chat-item-unseen" /> : null}
          <a data-toggle="dropdown">
            <i className="icon zmdi zmdi-more fs-18" />
          </a>
          <div className="dropdown-menu dropdown-menu-right">
            <a className="dropdown-item" onClick={() => this.handlePin(item)}>
              {isPinned ? $L('取消置顶') : $L('置顶')}
            </a>
            {!this._frame1 && (
              <a className="dropdown-item" onClick={() => this.handleOpenNew(item)}>
                {$L('新窗口打开')}
              </a>
            )}
            <a className="dropdown-item" onClick={() => this.handleRename(item)}>
              {$L('重命名')}
            </a>
            <a className="dropdown-item" onClick={() => this.handleDelete(item)}>
              {$L('删除')}
            </a>
          </div>
        </span>
      </li>
    )
  }

  handlePin(item) {
    $.post('/aibot2/post/chat-pin?chatid=' + item.chatid, () => this._loadChatList())
  }

  handleOpenNew(item) {
    if (this._frame1) return
    window.open(`${rb.baseUrl}/aibot/chat#chatid=${item.chatid}`, '_blank')
  }

  handleDelete(item) {
    $.post('/aibot2/post/chat-delete?chatid=' + item.chatid, () => this._loadChatList())
  }

  handleRename(item) {
    renderRbcomp(
      <DlgChatRename
        name={item.subject}
        onConfirm={(s) => {
          if (!$empty(s)) {
            $.post(`/aibot2/post/chat-rename?chatid=${item.chatid}&s=${$encode(s)}`, () => this._loadChatList(item.chatid))
          }
        }}
      />,
    )
  }

  toggleShow(showOrHide) {
    let show = !this.state.show
    if (showOrHide === true) show = true
    else if (showOrHide === false) show = false

    this.setState({ show: show }, () => {
      this.state.show && this._loadChatList()
    })
  }
}

// ~~

class Attach extends React.Component {
  render() {
    if (!this.state) return null

    // 输入框
    if (this.props._ChatInput) {
      return (
        <span className="chat-attach-badge" title={typeof this.state.name === 'string' ? this.state.name : null}>
          <span className="name">{this.state.name}</span>
          <a className="close" onClick={() => this.props._ChatInput.removeAttach(this.props.id)}>
            &times;
          </a>
        </span>
      )
    }

    // View
    if (this.state.viewUrl) {
      return (
        <a href={this.state.viewUrl} target="_blank" title={typeof this.state.name === 'string' ? this.state.name : $L('查看')}>
          {this.state.name}
        </a>
      )
    }
    return <a>{this.state.name}</a>
  }

  componentDidMount() {
    const props = this.props
    if (props.record) {
      $.get(`/commons/search/read-labels?id=${props.record}`, (res) => {
        const d = res.data || {}
        this.setState({
          name: `[${$L('记录')}] ${d[props.record] || '[DELETED]'}`,
          viewUrl: `${rb.baseUrl}/app/redirect?id=${props.record}&type=newtab`,
        })
      })
    } else if (props.listFilter) {
      this.setState({
        name: props.name || $L('列表数据'),
        viewUrl: `${rb.baseUrl}/app/${props.listFilter.entity}/list?via=`,
      })
    } else if (props.file) {
      this.setState({
        name: `[${$L('文件')}] ${$fileCutName(props.file)}`,
        viewUrl: rb.currentUser ? `${rb.baseUrl}/commons/file-view?src=` + $encode(props.file) : null,
      })
    } else if (props.skill) {
      this.setState({
        name: (
          <RF>
            <i className="mdi mdi-flash-outline" style={{ marginRight: 1 }} />
            <span>{props.skill + ''}</span>
          </RF>
        ),
      })
    } else if (props.refChat) {
      this.setState({
        name: (
          <RF>
            <i className="mdi mdi-comment-text-outline" style={{ marginRight: 3 }} />
            <span>{$L('引用会话')}</span>
          </RF>
        ),
        viewUrl: `${rb.baseUrl}/aibot/chat#chatid=${props.refChat}`,
      })
    }
  }

  val() {
    const props = this.props
    let rest = { id: props.id }
    if (props.record) {
      return { ...rest, record: props.record }
    }
    if (props.listFilter) {
      return { ...rest, listFilter: props.listFilter }
    }
    if (props.skill) {
      return { ...rest, skill: props.skill }
    }
    return null
  }
}

// 选择记录
class DlgChatRename extends RbAlert {
  renderContent() {
    return (
      <div className="form ml-3 mr-3">
        <div className="form-group">
          <label className="text-dark text-bold">{$L('重命名会话')}</label>
          <input type="text" className="form-control form-control-sm" placeholder={this.props.name || ''} defaultValue={this.props.name || ''} ref={(c) => (this._$name = c)} autoFocus />
        </div>
        <div className="form-group mb-2">
          <button type="button" className="btn btn-primary" onClick={this._onConfirm}>
            {$L('确定')}
          </button>
        </div>
      </div>
    )
  }

  _onConfirm = () => {
    typeof this.props.onConfirm === 'function' && this.props.onConfirm($(this._$name).val())
    this.hide()
  }
}

// 反馈输入弹窗（可选输入）
// eslint-disable-next-line no-unused-vars
class DlgFeedbackInput extends RbAlert {
  constructor(props) {
    super(props)
    this.state = { ...props, comment: '' }
  }

  renderContent() {
    const presets = ['回答不准确', '缺少内容', '实现不了我的要求', '回答中断了', '内容格式有问题']
    return (
      <div className="ml-6 mr-6">
        <h5 className="mb-2 text-bold">{$L('能告诉我们哪里不对吗')}</h5>
        <div className="mb-2 d-flex flex-wrap">
          {presets.map((p, idx) => (
            <a key={idx} className="badge badge-pill cursor-pointer mr-1 mb-1" onClick={() => this.setState({ comment: p })}>
              {p}
            </a>
          ))}
        </div>
        <textarea
          className="form-control form-control-sm"
          maxLength="200"
          placeholder={$L('您的反馈非常重要')}
          value={this.state.comment || ''}
          onChange={(e) => this.setState({ comment: e.target.value })}
          autoFocus
        />
        <div className="mt-3 mb-1">
          <button type="button" className="btn btn-primary" onClick={this._onConfirm}>
            {$L('提交')}
          </button>
        </div>
      </div>
    )
  }

  _onConfirm = () => {
    typeof this.props.onConfirm === 'function' && this.props.onConfirm(this.state.comment || '')
    this.hide()
    RbHighbar.success($L('感谢您的反馈'))
  }
}

// 选择列表数据
// eslint-disable-next-line no-unused-vars
class DlgAttachRecordList extends RbAlert {
  renderContent() {
    return (
      <div className="form ml-3 mr-3">
        <div className="form-group">
          <label className="text-bold">{$L('选择数据范围')}</label>
          <div ref={(c) => (this._$select = c)}>
            <label className="custom-control custom-control-sm custom-radio mb-2">
              <input className="custom-control-input" name="dataRange" type="radio" value="2" defaultChecked />
              <span className="custom-control-label">{$L('当前页的记录')}</span>
            </label>
            <label className="custom-control custom-control-sm custom-radio mb-2">
              <input className="custom-control-input" name="dataRange" type="radio" value="3" />
              <span className="custom-control-label">{$L('查询后的记录')}</span>
            </label>
            <label className="custom-control custom-control-sm custom-radio mb-1">
              <input className="custom-control-input" name="dataRange" type="radio" value="10" />
              <span className="custom-control-label">{$L('全部数据')}</span>
            </label>
          </div>
        </div>
        <div className="form-group mb-2">
          <button type="button" className="btn btn-primary" onClick={this._onConfirm}>
            {$L('确定')}
          </button>
        </div>
      </div>
    )
  }

  _onConfirm = () => {
    const s = $(this._$select).find('input:checked').val()
    typeof this.props.onConfirm === 'function' && this.props.onConfirm(s)
    this.hide()
  }
}

// ~~ 选择记录
class RecordSelectorModal2 extends RecordSelectorModal {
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
}

const FixMd = {
  fix(md) {
    return md
  },
}
