/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* global RichContent, $enableScrollTop */

const SharedChat = function ({ messages }) {
  return messages.map((m, idx) => {
    if (m.role === 'user') {
      return (
        <div className="chat-message" key={idx}>
          <div className="msg-user">
            {!$empty(m.content) && <div className="msg-content">{m.content}</div>}
            {m.attach && m.attach.length > 0 && (
              <div className="msg-attach">
                {m.attach.map((name, i) => (
                  <a key={i}>{name}</a>
                ))}
              </div>
            )}
          </div>
        </div>
      )
    }

    return (
      <div className="chat-message" key={idx}>
        <div className="msg-ai">
          <div className="avatar">
            <img src={`${rb.baseUrl}/assets/img/rex-logo-filled-512x512.png`} alt="AI" />
          </div>
          <div className="msg-content">
            <RichContent content={m.content || ''} />
          </div>
        </div>
      </div>
    )
  })
}

$(document).ready(() => {
  const messages = (window.__PageConfig && window.__PageConfig.messages) || []
  renderRbcomp(<SharedChat messages={messages} />, $('.J_content')[0], function () {
    $('.spinner-loading').remove()
    $('.J_content').removeClass('hide')
    $enableScrollTop()

    const dark = $darkPref()
    document.documentElement.classList.toggle('theme-dark2', dark)
    if (dark) {
      $('.J_content .markdown-body').attr('data-theme', 'dark')
    }
  })
})
