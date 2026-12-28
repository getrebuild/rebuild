/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

$(document).ready(() => {
  let isH5App40 = false
  if (window.top !== window.self) {
    try {
      isH5App40 = !!window.top.FrontJS5
      if (isH5App40) {
        // 非同源会抛出
      } else {
        parent.location.reload()
        return
      }
    } catch (e) {
      // ignore
    }
  }

  $('.h5-mobile.pwa>a').on('click', function () {
    if (!this.getAttribute('href')) return false
  })

  setTimeout(function () {
    const $a = $('.h5-mobile>a:eq(0)')
    const h = $a.attr('href') || ''
    $a.on('click', () => {
      if (h.includes('/apps-download')) {
        window.open(h, '_blank')
      }
    })

    if ($.browser.mobile) {
      $a.parent().html('<a href="' + $a.attr('href') + '">' + $a.html() + '</a>')
    } else {
      $('.h5-mobile img').attr('src', `${rb.baseUrl}/commons/barcode/render-qr?w=296&t=${$encode(h)}`)
    }

    if ($('html').hasClass('env-desktop5')) {
      $('#autoLogin').attr('checked', true)
    }
  }, 200)

  $.get('/user/live-wallpaper', (res) => {
    if (res.error_code !== 0 || !res.data) return

    const bgimg = new Image()
    bgimg.src = res.data
    bgimg.onload = function () {
      $('.rb-bgimg').animate({ opacity: 0 })
      setTimeout(() => {
        $('.rb-bgimg').css('background-image', `url(${res.data})`).attr('title', 'www.bing.com').animate({ opacity: 1 })
      }, 400)
    }
  })

  $('.vcode-row img').on('click', function () {
    $(this).attr('src', `captcha?${$random()}`)
  })

  // 密码显示/隐藏
  $('.passwd-toggle').on('click', function () {
    const $input = $('#passwd')
    const isHidden = $input.attr('type') === 'password'
    $input.attr('type', isHidden ? 'text' : 'password')
    $(this)
      .find('i')
      .attr('class', isHidden ? 'zmdi zmdi-eye' : 'zmdi zmdi-eye-off')
    $(this).attr('title', isHidden ? $L('隐藏密码') : $L('显示密码'))
    $input.focus()
  })

  $('#login-form').on('submit', function (e) {
    $stopEvent(e, true)

    const user = $val('#user'),
      passwd = $val('#passwd'),
      vcode = $val('.vcode-row input')

    if (!user || !passwd) return RbHighbar.create($L('请输入用户名和密码'))
    if ($('.vcode-row img').length > 0 && !vcode) return RbHighbar.create($L('请输入验证码'))

    const $btn = $('.login-submit button').button('loading')
    const url = `/user/user-login?user=${$encode(user)}&passwd=******&autoLogin=${$val('#autoLogin')}&vcode=${vcode || ''}`
    // eslint-disable-next-line no-undef
    $.post(url, $saltText(passwd), (res) => {
      if (res.error_code === 0) {
        const nexturl = $decode($urlp('nexturl'))
        let to = nexturl && nexturl.startsWith('http') ? null : nexturl
        if (res.data && res.data.login2FaMode) {
          to = `${rb.baseUrl}/user/login-2fa?token=${res.data.login2FaUserToken}`
          if (nexturl) to += `&nexturl=${$encode(nexturl)}`
        } else if (res.data && res.data.passwdExpiredDays) {
          to = `${rb.baseUrl}/settings/passwd-expired?d=${res.data.passwdExpiredDays}`
          if (nexturl) to += `&nexturl=${$encode(nexturl)}`
        } else if (res.data && res.data.passwdSafeType) {
          to = `${rb.baseUrl}/settings/passwd-safe?type=${res.data.passwdSafeType}`
          if (nexturl) to += `&nexturl=${$encode(nexturl)}`
        } else if (!to && res.data && res.data.onboarding) {
          to = `${rb.baseUrl}/onboarding?skip=1`
        } else if (!to) {
          to = `${rb.baseUrl}/dashboard/home`
        }

        location.replace(to)
      } else if (res.error_msg === 'VCODE') {
        location.reload()
      } else {
        $('.vcode-row img').trigger('click')
        $('.vcode-row input').val('')

        RbHighbar.create(res.error_msg)
        $btn.button('reset')
      }
    })
  })

  if ($urlp('error') === 'TempAuth') {
    RbHighbar.create($L('临时授权链接已过期'))
  }

  const tip2mob = $.browser.mobile && !isH5App40 && !$('body').hasClass('rb-navless40')
  if (tip2mob) {
    setTimeout(() => {
      RbAlert.create($L('是否需要切换到手机版访问？'), {
        onConfirm: function () {
          this.hide()
          location.href = $('.h5-mobile>a:eq(0)').attr('href').replace('/apps-download', '/h5app')
        },
      })
    }, 500)
  }

  // show
  $('.rb-login-loading').remove()
  $('.rb-login').show()
})

window.addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault()
  const $pwa = $('.h5-mobile.pwa')
  if ($pwa.hasClass('hide') || $pwa.find('>a').attr('href')) return
  let deferredPrompt = e
  $pwa.find('>a').on('click', () => {
    if (deferredPrompt) {
      deferredPrompt.prompt()
      deferredPrompt.userChoice.then((choiceRes) => {
        console.log('', choiceRes.outcome)
        deferredPrompt = null
      })
    }
  })
})
