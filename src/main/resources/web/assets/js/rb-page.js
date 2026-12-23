/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/
/* eslint-disable no-unused-vars */
/* !!! KEEP IT ES5 COMPATIBLE !!! */

// https://github.com/jeresig/jquery.hotkeys
// prettier-ignore
!function(e){function t(t){if('string'===typeof t.data){var s=t.handler,a=t.data.toLowerCase().split(' ');t.handler=function(t){if(this===t.target||!/textarea|select/i.test(t.target.nodeName)&&'text'!==t.target.type){var r='keypress'!==t.type&&e.hotkeys.specialKeys[t.which],f=String.fromCharCode(t.which).toLowerCase(),i='',h={};t.altKey&&'alt'!==r&&(i+='alt+'),t.ctrlKey&&'ctrl'!==r&&(i+='ctrl+'),t.metaKey&&!t.ctrlKey&&'meta'!==r&&(i+='meta+'),t.shiftKey&&'shift'!==r&&(i+='shift+'),r?h[i+r]=!0:(h[i+f]=!0,h[i+e.hotkeys.shiftNums[f]]=!0,'shift+'===i&&(h[e.hotkeys.shiftNums[f]]=!0));for(var o=0,c=a.length;o<c;o++)if(h[a[o]])return s.apply(this,arguments)}}}}e.hotkeys={version:'0.8',specialKeys:{8:'backspace',9:'tab',13:'return',16:'shift',17:'ctrl',18:'alt',19:'pause',20:'capslock',27:'esc',32:'space',33:'pageup',34:'pagedown',35:'end',36:'home',37:'left',38:'up',39:'right',40:'down',45:'insert',46:'del',96:'0',97:'1',98:'2',99:'3',100:'4',101:'5',102:'6',103:'7',104:'8',105:'9',106:'*',107:'+',109:'-',110:'.',111:'/',112:'f1',113:'f2',114:'f3',115:'f4',116:'f5',117:'f6',118:'f7',119:'f8',120:'f9',121:'f10',122:'f11',123:'f12',144:'numlock',145:'scroll',191:'/',224:'meta'},shiftNums:{'`':'~',1:'!',2:'@',3:'#',4:'$',5:'%',6:'^',7:'&',8:'*',9:'(',0:')','-':'_','=':'+',';':': ','\'':'"',',':'<','.':'>','/':'?','\\':'|'}},e.each(['keydown','keyup','keypress'],function(){e.event.special[this]={add:t}})}(jQuery)
// select2.zh-CN
// prettier-ignore
!(function(){if(jQuery&&jQuery.fn&&jQuery.fn.select2&&jQuery.fn.select2.amd){var e=jQuery.fn.select2.amd}return(e.define('select2/i18n/zh_CN',[],function(){return{errorLoading:function(){return'无法加载结果'},inputTooLong:function(e){var t=e.input.length-e.maximum,n='请删除'+t+'个字符';return n},inputTooShort:function(e){var t=e.minimum-e.input.length,n='请再输入至少'+t+'个字符';n='输入关键词搜索';return n},loadingMore:function(){return'加载更多结果'},maximumSelected:function(e){var t='最多只能选择'+e.maximum+'项';return t},noResults:function(){return'未找到结果'},searching:function(){return'搜索中...'},removeAllItems:function(){return'清除'}}}),{define:e.define,require:e.require})})()
// select2.zh-TW
// prettier-ignore
!(function(){if(jQuery&&jQuery.fn&&jQuery.fn.select2&&jQuery.fn.select2.amd){var e=jQuery.fn.select2.amd}return(e.define('select2/i18n/zh_TW',[],function(){return{errorLoading:function(){return'無法載入結果'},inputTooLong:function(e){var t=e.input.length-e.maximum,n='請刪除'+t+'個字符';return n},inputTooShort:function(e){var t=e.minimum-e.input.length,n='请再输入至少'+t+'个字符';n='輸入關鍵詞搜索';return n},loadingMore:function(){return'載入更多結果'},maximumSelected:function(e){var t='最多只能選擇'+e.maximum+'項';return t},noResults:function(){return'未找到結果'},searching:function(){return'搜索中...'},removeAllItems:function(){return'清除'}}}),{define:e.define,require:e.require})})()

function _GA() {
  var gaScript = document.createElement('script')
  gaScript.src = 'https://www.googletagmanager.com/gtag/js?id=G-ZCZHJPMEG7'
  gaScript.async = true
  gaScript.onload = function () {
    window.dataLayer = window.dataLayer || []
    function gtag() {
      window.dataLayer.push(arguments)
    }
    gtag('js', new Date())
    gtag('config', 'G-ZCZHJPMEG7')
  }
  var s = document.getElementsByTagName('script')[0]
  s.parentNode.insertBefore(gaScript, s)
}
_GA()

// 是否暗色模式（?theme=dark|light 或 Cookie，未指定时跟随系统）
var $darkPref = function () {
  var t = $urlp('theme')
  if (t === 'dark' || t === 'light') return t === 'dark'
  var c = (document.cookie.match(/(?:^|;\s*)rb\.ThemeDark2=(dark|light)/) || [])[1]
  return c ? c === 'dark' : window.matchMedia('(prefers-color-scheme: dark)').matches
}

// PAGE INITIAL
$(function () {
  // 多层 modal 处理
  $(document).on('show hide', '.modal input', function (e) {
    e.stopPropagation()
  })
  $(document)
    .on('show.bs.modal', '.modal', function () {
      var total = $('.modal.show:not(.aibot)').length + 1
      $('.modal-backdrop').css('opacity', '0')
      var zindex = $(this).hasClass('aibot') ? 1040 + total : parseInt(this.style.zIndex) || 1040 + total
      $(this).css('z-index', zindex)
    })
    .on('shown.bs.modal', '.modal', function () {
      var total = $('.modal.show:not(.aibot)').length
      $('.modal-backdrop:last').css({
        'z-index': 1040 + total - 1,
        'opacity': '',
      })
    })
    .on('hidden.bs.modal', '.modal', function () {
      if ($('.modal.show:not(.aibot)').length > 0) {
        $('body').addClass('modal-open')
        $('.modal-backdrop:last').css({
          'z-index': 1040 + $('.modal.show:not(.aibot)').length - 1,
          'opacity': '',
        })
      }
    })
    .on('keydown', function (e) {
      if (e.key === 'Escape') {
        var $modals = $('.modal.show')
        for (var i = $modals.length - 1; i >= 0; i--) {
          var inst = $($modals[i]).data('bs.modal')
          if (inst && inst._config && inst._config.keyboard === false) continue
          $($modals[i]).modal('hide')
          return false
        }
      }
    })

  // for `moment`
  if (window.moment) {
    window.moment.locale(rb.locale)
    window.moment.relativeTimeThreshold('d', 30)
  }

  // for `datetimepicker`
  $.fn.datetimepicker.defaults = {
    language: rb.locale.split('_')[0],
    fontAwesome: true,
    format: 'yyyy-mm-dd hh:ii',
    weekStart: 1,
    todayHighlight: true,
    showMeridian: false,
    keyboardNavigation: false,
    autoclose: true,
    minuteStep: 5,
  }

  // for `select2`
  $.fn.select2.defaults.set('width', '100%')
  $.fn.select2.defaults.set('language', rb.locale)
  $.fn.select2.defaults.set('allowClear', true)
  $.fn.select2.defaults.set('placeholder', '')
  $.fn.select2.defaults.set('templateResult', function (res) {
    return $('<span></span>').attr('title', res.text).text(res.text)
  })
  $.fn.select2.defaults.set('matcher', function (params, data) {
    return $select2MatcherAll(params, data)
  })
  // fix:backspace https://github.com/select2/select2/issues/3335
  var AllowClear = $.fn.select2.amd.require('select2/selection/allowClear')
  var _handleKeyboardClearOriginal = AllowClear.prototype._handleKeyboardClear
  AllowClear.prototype._handleKeyboardClear = function (_, e, container) {
    if (this.$element.prop('multiple')) return
    _handleKeyboardClearOriginal.call(this, _, e, container)
  }
  // fix:width https://github.com/select2/select2/issues/291#issuecomment-299824673
  var Search = $.fn.select2.amd.require('select2/selection/search')
  Search.prototype.resizeSearch = function () {
    var width = ''
    var widthParent = ''
    if (this.$search.attr('placeholder') !== '') {
      width = '100%'
      widthParent = '100%'
    } else {
      var minimumWidth = this.$search.val().length + 1
      width = minimumWidth * 0.75 + 'em'
      widthParent = 'auto'
    }
    this.$search.css('width', width)
    this.$search.closest('.select2-search--inline').css('width', widthParent)
  }
  // fix:select2:https://stackoverflow.com/questions/18487056/select2-doesnt-work-when-embedded-in-a-bootstrap-modal
  $.fn.modal.Constructor.prototype._enforceFocus = function () {}

  // navless/frame
  if (rb.commercial > 0 && (~~$urlp('navless') === 1 || ~~$urlp('frame') === 1) && location.href.indexOf('/pages/minapp/') === -1) $(document.body).addClass('rb-navless40')
  if (rb.commercial > 0 && window.__BOSSKEY === true) $('.bosskey-show').removeClass('bosskey-show')

  // scroller
  var $t = $('.rb-scroller')
  $t.perfectScrollbar()
  $addResizeHandler(function () {
    if ($.browser.msie) $('.left-sidebar-scroll').height($('.left-sidebar-spacer').height())
    $t.perfectScrollbar('update')
  })()

  // tooltip
  $('[data-toggle="tooltip"]').tooltip()

  // top-frame
  if ($('.rb-left-sidebar').length > 0) {
    $('.sidebar-elements>li>a').each(function () {
      var $this = $(this)
      $this.tooltip({
        placement: 'right',
        title: $this.find('span').text().trim(),
        delay: 200,
      })
    })

    _initNav()
    setTimeout(_initGlobalSearch, 500)
    setTimeout(_initGlobalCreate, 500)
  }

  var $hasNotification = $('.J_top-notifications')
  if ($hasNotification.length > 0) {
    $unhideDropdown($hasNotification).on('shown.bs.dropdown', _loadMessages)
    setTimeout(_checkMessage, 2000)
    // NEED: service-worker.js
    document.addEventListener('notificationclick', function () {})
  }

  var $hasUser = $('.J_top-user')
  if ($hasUser.length > 0) {
    $unhideDropdown($hasUser)
  }

  if (rb.isAdminUser) {
    var topPopover = function (el, content) {
      var pop_show_timer
      var pop_hide_timer
      var $pop = $(el)
        .popover({
          trigger: 'manual',
          placement: 'bottom',
          html: true,
          content: content,
          delay: { show: 200, hide: 0 },
        })
        .on('mouseenter', function () {
          pop_hide_timer && clearTimeout(pop_hide_timer)
          pop_show_timer = setTimeout(function () {
            $pop.popover('show')
          }, 200)
        })
        .on('mouseleave', function () {
          pop_show_timer && clearTimeout(pop_show_timer)
          pop_hide_timer = setTimeout(function () {
            $pop.popover('hide')
          }, 200)
        })
        .on('shown.bs.popover', function () {
          $('#' + $(this).attr('aria-describedby'))
            .find('.popover-body')
            .off('mouseenter')
            .off('mouseleave')
            .on('mouseenter', function () {
              pop_hide_timer && clearTimeout(pop_hide_timer)
              $pop.popover('show')
            })
            .on('mouseleave', function () {
              pop_show_timer && clearTimeout(pop_show_timer)
              $pop.popover('hide')
            })
        })
      return $pop
    }

    $('html').addClass('admin')
    if (rb.isAdminVerified !== true) $('.admin-verified').remove()
    if (location.href.indexOf('/admin/') > -1) {
      $('.admin-settings').remove()
    } else if (rb.isAdminVerified) {
      $('.admin-settings a>.icon').addClass('text-danger')
      topPopover($('.admin-settings a'), '<div class="p-1">' + $L('当前已启用管理中心访问功能，如不再使用建议你 [取消访问](#)').replace('#', 'javascript:_cancelAdmin()') + '</div>')
    }

    $.get('/user/admin-dangers', function (res) {
      if (res.data && res.data.length > 0) {
        $('.admin-danger').removeClass('hide')
        var dd = ['<div class="admin-danger-list">']
        $(res.data).each(function () {
          dd.push('<div>' + this + '</div>')
        })
        dd.push('</div>')
        topPopover($('.admin-danger a'), dd.join(''))

        var seText = null
        $(res.data).each(function () {
          if (String(this).indexOf('buy-license?type=fw') > -1) seText = String(this)
        })
        if (seText) {
          var days = (seText.match(/<b>(\d+)<\/b>/) || [])[1]
          var now = new Date()
          var last = window.localStorage && localStorage.getItem('SupportExpireNotified')
          var mark = null
          if (days === null || ~~days <= 7) {
            var today = now.toISOString().slice(0, 10)
            if (last !== today) mark = today
          } else if (!last || isNaN(Number(last)) || (now.getTime() - Number(last)) / 86400000 >= 7) {
            mark = String(now.getTime())
          }
          if (mark) {
            localStorage.setItem('SupportExpireNotified', mark)
            setTimeout(function () {
              RbAlertFree43.createSupportExpire45(seText)
            }, 1200)
          }
        }
      }
    })
  } else {
    $('.admin-show, .admin-danger').remove()
  }

  var bosskey = 0
  $(document).on('keyup.bosskey', function (e) {
    if (e.code === 'ShiftLeft') {
      if (++bosskey === 6) {
        $('.bosskey-show').removeClass('bosskey-show')
        typeof window.bosskeyTrigger === 'function' && window.bosskeyTrigger()
        window.__BOSSKEY = true
      }
    } else {
      bosskey = 0
    }
  })
  window.__BOSSKEY = window.__BOSSKEY || location.href.includes('bosskey=show')

  // on window.onresize
  $(window).on('resize', function () {
    $setTimeout(
      function () {
        $addResizeHandler()()
      },
      120,
      'resize-window',
    )
  })

  // help-link
  var helpLink = $('meta[name="page-help"]').attr('content')
  if (helpLink) $('.page-help>a').attr('href', helpLink)
  else if (location.href.indexOf('/admin/') === -1) $('.page-help>a').attr('href', 'https://getrebuild.com/docs/manual/')

  // 内容区自适应高度
  $('div[data-fullcontent]').each(function () {
    var $this = $(this)
    var offset = ~~$this.data('fullcontent')
    if (offset > 0) {
      $addResizeHandler(function () {
        $this.css('min-height', $(window).height() - offset)
      })()
    }
  })

  // theme
  $('.use-theme a').on('click', function () {
    var theme = $(this).data('theme')
    $.get('/commons/theme/set-use-theme?theme=' + theme, function () {
      location.reload(true)
    })
  })

  var $topNavs = $('.navbar .navbar-collapse>.navbar-nav a')
  if ($topNavs.length > 1) {
    document.onvisibilitychange = function () {
      if (document.visibilityState !== 'visible') return

      var active = $('.navbar .navbar-collapse>.navbar-nav li.active>a').attr('href')
      if (active) {
        active = $urlp('def', '?' + active.split('?')[1])
        if (active) {
          active = active.split(':')
          $.cookie('AppHome.Nav', active[0], { expires: 30 })
          $.cookie('AppHome.Dash', active[1] || '', { expires: 30 })
        }
      }
    }
  }

  // v4.6 AI 入口
  var $ai = $('.aibot-shift a')
  if ($ai[0]) {
    var _FN = function () {
      window.AiBot && window.AiBot.init({ chatid: $storage.get('__AiBotLastChatId') }, true)
    }
    $ai.on('click', _FN)
    $(document).on('keydown.aibot', null, 'shift+/', function (e) {
      $stopEvent(e, true)
      _FN()
    })
  }

  // 加载展示组件
  $getScript('//getrebuild.com/js/_market/rbm.js?v=4.6', function () {
    var ctx = {
      ver: rb.ver,
      sn: $('a[data-sn]').attr('data-sn') || '',
      page: (location.pathname || '').replace(rb.baseUrl || '', ''),
      url: location.href,
      commercial: rb.commercial,
      locale: rb.locale,
      isAdmin: !!rb.isAdminUser,
      aiBot: rb._allowUseAiBot ? rb._aibotName || 'Rex AI' : '',
    }
    window.__RBM && window.__RBM.load(ctx)
  })
})

$(window).on('load', function () {
  if (window.__LAB_COMMERCIAL11_NORB) {
    $('a[target="_blank"]').each(function () {
      if (($(this).attr('href') || '').indexOf('getrebuild.com') > -1) $(this).removeAttr('href')
    })
  }
  // vConsole
  if (window.VConsole) new window.VConsole()
})

// 取消管理中心访问
var _cancelAdmin = function () {
  $.post('/user/admin-cancel', function (res) {
    if (res.error_code === 0) {
      $('.admin-settings a>.icon').removeClass('text-danger')
      $('.admin-settings a').popover('dispose')
      rb.isAdminVerified = false
    }
  })
}
// 初始化导航菜单
var _initNav = function () {
  var isOffcanvas = $('.rb-offcanvas-menu').length > 0 // Float mode

  // nav
  if (isOffcanvas) {
    $('.rb-toggle-left-sidebar').on('click', function () {
      $(document.body).toggleClass('open-left-sidebar')
      return false
    })
    $('.sidebar-elements>li>a').tooltip('disable')
  } else {
    var $sidebar = $('.rb-collapsible-sidebar')
    if (!$sidebar.hasClass('rb-collapsible-sidebar-collapsed')) {
      $('.sidebar-elements>li>a').tooltip('disable')
    }

    $('.rb-toggle-left-sidebar').on('click', function () {
      $sidebar.toggleClass('rb-collapsible-sidebar-collapsed')
      $('.sidebar-elements>li>a').tooltip('toggleEnabled')

      var collapsed = $sidebar.hasClass('rb-collapsible-sidebar-collapsed')
      $.cookie('rb.sidebarCollapsed', collapsed, { expires: 180 })

      if (collapsed) {
        $sidebar.find('.parent.open').each(function () {
          $(this).find('>a')[0].click()
        })
      }

      $addResizeHandler()()
    })
  }

  if (!$('.rb-collapsible-sidebar').hasClass('rb-collapsible-sidebar-collapsed')) {
    $('.sidebar-elements>li.parent.open').each(function () {
      var $sm = $(this).find('.sub-menu')
      if (!$sm.hasClass('visible')) $sm.addClass('visible')
    })
  }

  // sub-nav
  var $currsntSubnav

  // MinNav && SubnavOpen
  function closeSubnav() {
    if ($('.rb-collapsible-sidebar').hasClass('rb-collapsible-sidebar-collapsed') && $currsntSubnav && $currsntSubnav.hasClass('open')) {
      $currsntSubnav.removeClass('open')
      $currsntSubnav.find('.sub-menu').removeClass('visible')
    }
  }

  $('.sidebar-elements li.parent').on('click', function (e) {
    $stopEvent(e, true)
    var $this = $(this)
    var $sub = $this.find('.sub-menu')
    // eslint-disable-next-line eqeqeq
    if (!($currsntSubnav && $currsntSubnav.data('id') === $this.data('id'))) closeSubnav()

    $sub.toggleClass('visible')
    $currsntSubnav = $this
    $this.find('a').eq(0).tooltip('hide')

    if ($sub.hasClass('visible')) $this.addClass('open')
    else $this.removeClass('open')

    $('.left-sidebar-scroll').perfectScrollbar('update')
  })

  $('.sidebar-elements li.parent .sub-menu').on('click', function (e) {
    e.stopPropagation()
  })

  $(document.body).on('click', function () {
    closeSubnav()
    if (isOffcanvas) {
      $(document.body).removeClass('open-left-sidebar')
    }
  })

  var $activeNav = $('.sidebar-elements li.active')
  if (!($activeNav.attr('class') || '').contains('nav_entity-') && $activeNav.parents('li.parent').length > 0) {
    $activeNav.parents('li.parent').addClass('active').first().trigger('click')
    $(document.body).trigger('click')
  }

  $('.nav-settings').on('click', function () {
    RbModal.create('/p/settings/nav-settings', $L('设置导航菜单'))
  })
  $('.nav-settings-admin').on('click', function () {
    if (rb.commercial < 1) {
      RbAlertFree43.create($L('免费版不支持此功能 [(查看详情)](https://getrebuild.com/docs/rbv-features)'))
    } else {
      RbModal.create('/p/settings/nav-settings-admin', $L('配置管理中心功能'))
    }
  })

  // small-width
  $('.left-sidebar-toggle')
    .on('click', function () {
      $('.rb-collapsible-sidebar').toggleClass('rb-collapsible-sidebar-collapsed')
      $('.left-sidebar-spacer').toggleClass('open')
    })
    .text($('.left-sidebar-content li.active>a:last').text() || 'REBUILD')

  if ($('.page-aside .aside-header').length > 0) {
    $('.page-aside .aside-header').on('click', function () {
      $(this).toggleClass('collapsed')
      $('.page-aside .aside-nav').toggleClass('show')
    })
  }

  setTimeout(function () {
    $('sup.rbv').attr('title', $L('增值功能'))
  }, 400)

  // active outer-nav
  var urls = location.href.split('#')[0].split('/')
  var navUrl = '/' + urls.slice(3).join('/')
  var $navHit = $('.sidebar-elements a[href="' + navUrl + '"]')
  if ($navHit.length > 0 && !$navHit.parent().hasClass('active')) {
    $('.sidebar-elements li.active:not(.parent)').removeClass('active')
    $navHit.parent().addClass('active')
    // nav parent
    var $parent = $navHit.parents('li.parent:not(.active)')
    if ($parent.length > 0) {
      $parent.addClass('active')
      // no default open
      if (!$parent.hasClass('open')) $parent.first().trigger('click')
    }
  }

  // active top-nav
  var topnav = $.cookie('AppHome.Nav')
  if (topnav) {
    $('.navbar-collapse .nav-item[data-id="' + topnav + '"]').addClass('active')
  }
  // v4.1 自动折叠
  var $topNavs = $('.navbar-collapse a.nav-link.text-ellipsis')
  if ($topNavs.length >= 2) {
    $topNavs.each(function () {
      var $this = $(this)
      var $a = $this.clone().attr('class', 'dropdown-item')
      if ($this.parent().hasClass('active')) $a.addClass('active')
      $a.attr('data-id', $this.parent().attr('data-id'))
      $a.appendTo('.navbar-more41 .dropdown-menu')
    })

    $addResizeHandler(function () {
      // reset
      $topNavs.removeClass('hide')
      $('.navbar-more41').addClass('hide')
      // calc
      var ww = $(window).width()
      var ow = $('.rb-navbar-header').width() + $('.rb-right-navbar').width()
      var nw = $('.navbar-collapse .navbar-nav').width()
      if (ww > 768 && ow + nw + 80 > ww) {
        $('.navbar-more41').removeClass('hide')
        $('.navbar-more41 .dropdown-menu a').addClass('hide')

        for (var i = $topNavs.length; i > 1; i--) {
          var $last = $topNavs.eq(i - 1)
          $last.addClass('hide')
          var dataid = $last.parent().data('id')
          $('.navbar-more41 .dropdown-menu a[data-id="' + dataid + '"]').removeClass('hide')

          // check
          nw = $('.navbar-collapse .navbar-nav').width()
          if (ow + nw + 80 < ww) break
        }
      }
    })()
  }

  if ($('.sidebar-elements').length) {
    _refreshFilterBadge()

    // remove empty divider
    $('.sidebar-elements .divider').each(function () {
      if (!$(this).next().find('>a')[0]) $(this).remove()
    })
  }
}

var _checkMessage__state = 0
// 检查新消息
var _checkMessage = function () {
  $.get('/notification/check-state', function (res) {
    if (res.error_code > 0) return

    $('.J_top-notifications .badge').text(res.data.unread)
    if (res.data.unread > 0) {
      $('.J_top-notifications .indicator').removeClass('hide')
      if (window.__LAB_SHOW_INDICATORNUM42) $('.J_top-notifications .indicator').text(res.data.unread > 9999 ? '9999+' : res.data.unread)
    } else {
      $('.J_top-notifications .indicator').addClass('hide').text('')
    }

    if (_checkMessage__state !== res.data.unread) {
      _checkMessage__state = res.data.unread
      if (_checkMessage__state > 0) {
        if (!window.__title) window.__title = document.title
        document.title = '(' + _checkMessage__state + ') ' + window.__title

        if (location.href.indexOf('/admin/') > -1 || location.href.indexOf('/notifications') > -1) {
          // 不显示通知
        } else {
          if (~~($.cookie('rb.NotificationShow') || 0) !== _checkMessage__state) {
            $showNotification(
              $L('你有 %d 条未读通知', _checkMessage__state),
              function () {
                location.href = rb.baseUrl + '/notifications'
              },
              function () {
                $.cookie('rb.NotificationShow', _checkMessage__state, { expires: null })
              },
            )
          }
        }
      } else if (window.__title) {
        document.title = window.__title
      }
      _loadMessages__state = false
    }

    _showStateMM(res.data.mm)
    // _showStateST(res.data.st)  // FIXME 4.0禁用，未考虑时区问题
    setTimeout(_checkMessage, rb.env === 'dev' ? 9000 : 3000)
  })
}
var _loadMessages__state = false
var _loadMessages = function () {
  if (_loadMessages__state) return

  var $ul = $('.rb-notifications .content ul').empty()
  if ($ul.find('li').length === 0) {
    $('<li class="text-center mt-3 mb-3"><i class="zmdi zmdi-refresh zmdi-hc-spin fs-18"></i></li>').appendTo($ul)
  }

  $.get('/notification/messages?pageSize=10&preview=true', function (res) {
    $ul.empty()
    $(res.data).each(function (idx, item) {
      var $o = $('<li class="notification"></li>').appendTo($ul)
      if (item[3] === true) $o.addClass('notification-unread')
      $o = $('<a class="a" href="' + rb.baseUrl + '/notifications#' + (item[3] ? 'unread=' : 'all=') + item[4] + '"></a>').appendTo($o)
      $('<div class="image"><img src="' + rb.baseUrl + '/account/user-avatar/' + item[0][0] + '" alt="Avatar"></div>').appendTo($o)
      $o = $('<div class="notification-info"></div>').appendTo($o)
      var $m = $('<div class="text text-truncate"></div>').appendTo($o)
      $m.attr('title', item[1]).text(item[1])
      $('<span class="date">' + $fromNow(item[2]) + '</span>').appendTo($o)
    })

    _loadMessages__state = true
    if (res.data.length === 0) $('<li class="text-center mt-4 mb-4 text-muted">' + $L('暂无通知') + '</li>').appendTo($ul)
  })
}

var _showStateMM = function (mm) {
  if ($.cookie('mm_gritter_cancel')) return
  if (mm) {
    var $mm = $('#mm_gritter')
    if ($mm[0]) {
      $mm.html(mm.msg)
    } else {
      $mm = $('<div id="mm_gritter"></div>')
      $mm.html(mm.msg)
      RbGritter.create(WrapHtml($mm.prop('outerHTML')), {
        timeout: (mm.time + 60) * 1000,
        type: 'danger',
        icon: 'mdi-server-off',
        onCancel: function () {
          var expires = moment()
            .add(Math.min(mm.time - 30, 300), 'seconds')
            .toDate()
          $.cookie('mm_gritter_cancel', mm.time, { expires: expires })
        },
        id: 'mm_gritter',
      })
    }
  } else {
    RbGritter.remove('mm_gritter')
  }
}
var _showStateST = function (st) {
  if ($.cookie('st_gritter_cancel')) return
  st = Math.abs(moment().diff(st, 'seconds'))
  if (st > 60) {
    if (!$('#gritter-item-st_gritter')[0]) {
      RbGritter.create($L('本地计算机与服务器时间存在加大差异，建议立即校正。'), {
        timeout: 60 * 1000,
        type: 'danger',
        icon: 'mdi-clock-remove-outline',
        onCancel: function () {
          $.cookie('st_gritter_cancel', st, { expires: 1 })
        },
        id: 'st_gritter',
      })
    }
  } else {
    RbGritter.remove('st_gritter')
  }
}

// v4.3,4.4 导航条徽标
var _refreshFilterBadge = function () {
  $('.sidebar-elements span[data-filter]').each(function () {
    var $this = $(this)
    var filterId = $this.data('filter')
    var c = $storage.get('NavFilterBadge-' + filterId)
    if (c) $this.text(c)

    // Click to storage
    $this.parents('a').on('click', function () {
      $storage.set('AdvFilter-' + $(this).parent().data('entity'), filterId)
    })

    if (!$this.hasClass('hide')) {
      $.get('/app/entity/filter-badge?filter=' + filterId, function (res) {
        $this.text(res.data || '')
        $storage.set('NavFilterBadge-' + filterId, res.data || '')
      })
    }
  })
}

// 全局搜索
var _initGlobalSearch = function () {
  // $unhideDropdown('.global-search')
  var $gs = $('.global-search .dropdown-menu')

  $('.global-search2>a').on('click', function () {
    _showGlobalSearch($storage.get('GlobalSearch-gs'), $gs)
    $('.search-container input')[0].focus()
    setTimeout(function () {
      $('.search-container .dropdown-toggle').dropdown('toggle')
    }, 100)
  })

  // v4.5
  if (rb._allowUseAiBot === true) {
    $('<a class="badge aibot-quick" data-aibot="1"><i class="icon mdi mdi-shimmer ai-color"></i> ' + $L('用 Rex AI 搜索') + '</a>').appendTo($gs)
  }

  $('.sidebar-elements li').each(function (idx, item) {
    var $item = $(item)
    var $a = $item.find('>a')
    if (!$item.hasClass('parent') && ($item.attr('class') || '').contains('nav_entity-')) {
      $('<a class="badge" data-url="' + $a.attr('href') + '" data-entity="' + ($a.parent().data('entity') || '') + '">' + $escapeHtml($a.text()) + '</a>').appendTo($gs)
    } else if ($item.hasClass('nav_entity--PROJECT') && $item.hasClass('parent')) {
      $('<a class="badge QUERY" data-url="' + rb.baseUrl + '/project/search">' + $escapeHtml($a.text()) + '</a>').appendTo($gs)
    }
  })

  var $es = $gs.find('a').on('click', function () {
    var s = ($('.search-input-gs').val() || '').trim()
    if ($(this).hasClass('aibot-quick')) {
      $('.search-container .dropdown-toggle').dropdown('toggle')
      var content = s || $L('帮我找一条记录，先问我要找什么。')
      window.AiBot && window.AiBot.init({ preset: { content: content, autoSend: true } }, false)
      return
    }
    $storage.set('GlobalSearch-gs', s || '')
    location.href = $(this).data('url') + ($(this).hasClass('QUERY') ? '?' : '#') + 'gs=' + $encode(s)
  })
  if ($es.length === 0) return

  var _tryActive = function ($active, $el) {
    if ($el.length) {
      $active.removeClass('active')
      $el.addClass('active')
    }
  }

  $es.eq(0).addClass('active')
  $('.global-search input').on('keydown', function (e) {
    var $active = $('.global-search a.active')
    if (e.keyCode === 37 || e.keyCode === 38) {
      var $prev = $active.prev()
      if (!$prev[0]) $prev = $es.last()
      _tryActive($active, $prev)
    } else if (e.keyCode === 39 || e.keyCode === 40) {
      var $next = $active.next()
      if (!$next[0]) $next = $es.first()
      _tryActive($active, $next)
    } else if (e.keyCode === 13) {
      var s = ($('.search-input-gs').val() || '').trim()
      if ($active.hasClass('aibot-quick')) {
        $('.search-container .dropdown-toggle').dropdown('toggle')
        var content = s || $L('帮我找一条记录，先问我要找什么。')
        window.AiBot && window.AiBot.init({ preset: { content: content, autoSend: true } }, false)
        return
      }
      $storage.set('GlobalSearch-gs', s || '')
      location.href = $active.data('url') + ($active.hasClass('QUERY') ? '?' : '#') + 'gs=' + $encode(s)
    }
  })

  // v4.2: hotkey `/`
  $(document).on('keydown', null, '/', function (e) {
    if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA' || e.target.isContentEditable)) return
    $stopEvent(e, true)
    $('.global-search2>a').trigger('click')
  })
}
var _showGlobalSearch = function (gs, $gs) {
  if (gs && $('.search-container').hasClass('hide')) {
    $('.search-container input').val($decode(gs))
  }
  $('.global-search2>a').hide()
  $('.search-container').removeClass('hide')

  if (window.__PageConfig && window.__PageConfig.entity && window.__PageConfig.entity[0] && $gs) {
    var $a = $gs.find('a[data-entity="' + window.__PageConfig.entity[0] + '"]')
    if ($a[0]) {
      $gs.find('a.active').removeClass('active')
      $a.addClass('active')
    }
  }
}

// 全局新建
var _initGlobalCreate = function () {
  var $gc = $('.global-create2 .dropdown-menu')

  // v4.5
  if (rb._allowUseAiBot === true) {
    $('<a class="dropdown-item aibot-quick"><i class="icon mdi mdi-shimmer ai-color"></i>' + $L('用 Rex AI 新建') + '</a>')
      .appendTo($gc)
      .on('click', function () {
        var content = $L('帮我新建一条记录，先问我要建哪类记录、填哪些内容。')
        window.AiBot && window.AiBot.init({ preset: { content: content, autoSend: true } }, false)
      })
  }

  var entities = []
  $('.sidebar-elements li').each(function () {
    var e = $(this).data('entity')
    if (e && e !== '$PARENT$' && !entities.contains(e)) entities.push(e)
  })
  if (entities.length === 0) return

  $.get('/app/entity/extras/check-creates?entity=' + entities.join(','), function (res) {
    if (res.data && res.data.length > 0) {
      $gc.perfectScrollbar()
      $(res.data).each(function () {
        var $item = $('<a class="dropdown-item"><i class="icon zmdi zmdi-' + this.icon + '"></i>' + this.entityLabel + '</a>').appendTo($gc)
        var _this = this
        $item.on('click', function () {
          RbFormModal.create({ title: $L('新建%s', _this.entityLabel), entity: _this.entity, icon: _this.icon, showExtraButton: true })
        })
      })
    }
  })
}

// 清理 dropdown 菜单
var $cleanMenu = function (mbg) {
  var $mbg = $(mbg)
  var $mbgMenu = $mbg.find('.dropdown-menu')

  var $first = $mbgMenu.children().first()
  if ($first.hasClass('dropdown-divider')) $first.remove()
  var $last = $mbgMenu.children().last()
  if ($last.hasClass('dropdown-divider')) $last.remove()

  $($mbgMenu.children()).each(function () {
    var $this = $(this)
    if ($this.hasClass('hide')) $this.remove()
  })

  // remove btn
  if ($mbgMenu.children().length === 0) $mbg.remove()
}
var $cleanDropdown = $cleanMenu

// 点击 dropdown-menu 不隐藏
var $unhideDropdown = function (dp) {
  return $(dp).on({
    'hide.bs.dropdown': function (e) {
      if (!e.clickEvent || !e.clickEvent.target) return
      var $target = $(e.clickEvent.target)
      if ($target.hasClass('dropdown-menu') || $target.parents('.dropdown-menu').length === 1) {
        return false
      }
    },
  })
}

// 获取附件文件名
var $fileCutName = function (fileName, clearExt) {
  fileName = fileName.split('?')[0]
  fileName = fileName.split('/')
  fileName = fileName[fileName.length - 1]
  var splitIndex = fileName.indexOf('__')
  fileName = splitIndex === -1 ? fileName : fileName.substr(splitIndex + 2)
  if (clearExt === true) fileName = fileName.substr(0, fileName.lastIndexOf('.'))
  return fileName
}

// 获取附件文件扩展名
var $fileExtName = function (fileName) {
  fileName = (fileName || '').toLowerCase()
  fileName = fileName.split('?')[0]
  fileName = fileName.split('.')
  return fileName.length < 2 ? '?' : fileName[fileName.length - 1]
}

// Uploader 组件（自动判断使用七牛或本地）
var $createUploader = function (input, next, complete, error) {
  var $file = $(input).off('change')
  var onlyImage = $file.attr('accept') === 'image/*' // 仅图片
  var up2Local = $file.data('local') // 强制上传本地
  var noname = $file.data('noname') || false // 使用随机文件名
  var updir = $encode($file.data('updir')) // 指定目录
  if (!$file.attr('data-maxsize')) $file.attr('data-maxsize', 1048576 * (rb._uploadMaxSize || 200)) // default 200MB

  var useToken = rb.csrfToken ? '&_csrfToken=' + rb.csrfToken : ''
  var putExtra = onlyImage ? { mimeType: ['image/*'] } : null

  // https://developer.qiniu.com/kodo/1283/javascript
  function _qiniuUpload(file) {
    $.get('/filex/qiniu/upload-keys?file=' + $encode(file.name) + '&noname=' + noname + '&updir=' + updir + useToken, function (res) {
      var o = qiniu.upload(file, res.data.key, res.data.token, putExtra, { forceDirect: true, useCdnDomain: true })
      o.subscribe({
        next: function (res) {
          typeof next === 'function' && next({ percent: res.total.percent, file: file })
        },
        error: function (err) {
          var msg = (err.message || err.error || 'UnknowError').toUpperCase()
          if (onlyImage && msg.contains('FILE TYPE')) {
            RbHighbar.create($L('请上传图片'))
          } else if (msg.contains('EXCEED FSIZELIMIT')) {
            RbHighbar.create($L('超出文件大小限制'))
          } else {
            RbHighbar.error($L('上传失败，请稍后重试') + ': ' + msg)
          }
          console.log('Upload error :', err)
          typeof error === 'function' && error({ error: msg, file: file })
          return false
        },
        complete: function (res) {
          if (file.size > 0 && up2Local !== 'temp') {
            $.post('/filex/store-filesize?fs=' + file.size + '&fp=' + $encode(res.key) + useToken)
          }
          typeof complete === 'function' && complete({ key: res.key, file: file })
        },
      })
    })
  }

  function _onH5UploadError(err, file) {
    console.log('Upload error :', err)
    if (err && err.status === 413) {
      RbHighbar.error($L('上传失败，请稍后重试') + ': ' + err.status + '#' + err.statusText)
    } else {
      RbHighbar.error($L('上传失败，请稍后重试'))
    }
    typeof error === 'function' && error({ error: err, file: file })
    $file.val(null) // reset
  }

  // Qiniu-Cloud
  if (window.qiniu && rb.storageUrl && !up2Local) {
    var acceptType = $file.attr('accept')
    $file.on('change', function () {
      for (var i = 0; i < this.files.length; i++) {
        // @see jquery.html5uploader.js
        // eslint-disable-next-line no-undef
        if (html5Uploader_checkAccept(this.files[i], acceptType)) {
          _qiniuUpload(this.files[i])
        } else {
          RbHighbar.create(onlyImage ? $L('请上传图片') : $L('上传文件类型错误'))
        }
      }
    })
  }
  // Local-Disk
  else {
    var idname = $file.attr('id') || $file.attr('name') || $random('H5UP-')
    $file.html5Uploader({
      name: idname,
      postUrl: rb.baseUrl + '/filex/upload?iw=' + $encode(window.__LAB_IWTEXT42) + '&temp=' + (up2Local === 'temp') + '&noname=' + noname + '&updir=' + updir + useToken,
      onSelectError: function (file, err) {
        if (err === 'ErrorType') {
          RbHighbar.create(onlyImage ? $L('请上传图片') : $L('上传文件类型错误'))
          return false
        } else if (err === 'ErrorMaxSize') {
          RbHighbar.create($L('超出文件大小限制'))
          return false
        }
      },
      onServerProgress: function (e, file) {
        typeof next === 'function' && next({ percent: (e.loaded * 100) / e.total, file: file })
      },
      onSuccess: function (e, file) {
        e = $.parseJSON(e.currentTarget.response)
        if (e.error_code === 0) {
          if (file.size > 0 && up2Local !== 'temp') {
            $.post('/filex/store-filesize?fs=' + file.size + '&fp=' + $encode(e.data) + useToken)
          }
          complete({ key: e.data, file: file })
        } else {
          RbHighbar.error($L('上传失败，请稍后重试'))
          typeof error === 'function' && error({ error: e.error_msg, file: file })
        }

        $file.val(null) // reset
      },
      onClientError: _onH5UploadError,
      onClientAbort: _onH5UploadError,
      onServerError: _onH5UploadError,
      onServerAbort: _onH5UploadError,
    })
  }
}

// 多文件上传
// FIXME 有并发上传问题
var $multipleUploader = function (input, complete) {
  var mp
  var mp_inpro = []
  var mp_end = function (name) {
    if (mp_inpro === 0) mp_inpro = []
    else mp_inpro.remove(name)
    if (mp_inpro.length > 0) return
    setTimeout(function () {
      if (mp) mp.end()
      mp = null
    }, 510)
  }

  $createUploader(
    input,
    function (res) {
      if (!mp_inpro.includes(res.file.name)) mp_inpro.push(res.file.name)
      if (!mp) mp = new Mprogress({ template: 2, start: true })
      mp.set(res.percent / 100) // 0.x
    },
    function (res) {
      mp_end(res.file.name)
      complete(res)
    },
    function () {
      mp_end(0)
    },
  )
}

// 拖拽上传
var $dropUpload = function (dropArea, pasteAreaOrCb, cb) {
  if (typeof pasteAreaOrCb === 'function') {
    cb = pasteAreaOrCb
    pasteAreaOrCb = null
  }

  var $da = $(dropArea)
    .on('dragenter', function (e) {
      $stopEvent(e, true)
    })
    .on('dragover', function (e) {
      $stopEvent(e, true)
      if (e.originalEvent.dataTransfer) e.originalEvent.dataTransfer.dropEffect = 'copy'
      $da.addClass('drop')
    })
    .on('dragleave', function (e) {
      $stopEvent(e, true)
      $da.removeClass('drop')
    })
    .on('drop', function (e) {
      $stopEvent(e, true)
      var files = e.originalEvent.dataTransfer ? e.originalEvent.dataTransfer.files : null
      cb(files)
      $da.removeClass('drop')
    })

  // Ctrl+V
  if (pasteAreaOrCb) {
    $(pasteAreaOrCb).on('paste.file', function (e) {
      var data = e.clipboardData || e.originalEvent.clipboardData || window.clipboardData
      if (data && data.items && data.files && data.files.length > 0) {
        $stopEvent(e, true)
        cb(data.files)
      }
    })
  }
}

// 卸载 React 组件（顶级组件才能卸载）
var $unmount = function (container, delay, keepContainer, root18) {
  if (!container) return
  var $c = $(container)
  setTimeout(function () {
    if (root18) root18.unmount()
    else ReactDOM.unmountComponentAtNode($c[0]) // return is unmounted

    if (keepContainer !== true && $c.prop('tagName') !== 'BODY') $c.remove()
  }, delay || 1000)
}

// 初始化引用字段（搜索）
var $initReferenceSelect2 = function (el, option) {
  var search_input = null
  var select2Option = {
    placeholder: option.placeholder || $L('选择%s', option.label),
    minimumInputLength: 0,
    maximumSelectionLength: $(el).attr('multiple') ? 999 : 2,
    ajax: {
      url: '/commons/search/' + (option.searchType || 'reference'),
      delay: 300,
      data: function (params) {
        search_input = params.term
        var query = {
          entity: option.entity,
          field: option.name,
          q: params.term,
        }
        if (option && typeof option.wrapQuery === 'function') return option.wrapQuery(query)
        else return query
      },
      processResults: function (data) {
        return { results: data.data }
      },
    },
    language: {
      noResults: function () {
        return $trim(search_input).length > 0 ? $L('未找到结果') : $L('输入关键词搜索')
      },
      inputTooShort: function () {
        return $L('输入关键词搜索')
      },
      searching: function () {
        return $L('搜索中')
      },
      maximumSelected: function () {
        return $L('只能选择 1 项')
      },
      removeAllItems: function () {
        return $L('清除')
      },
    },
    theme: 'default ' + (option.appendClass || ''),
    templateResult: option.templateResult || $select2OpenTemplateResult,
  }
  return $(el).select2(select2Option)
}

// 搜索 text/id
// https://select2.org/searching#customizing-how-results-are-matched
var $pinyinLoading = false
var $select2MatcherAll = function (params, data) {
  if (!window.pinyinPro && !$pinyinLoading) {
    $pinyinLoading = true
    $usePinyin(function () {
      $pinyinLoading = false
      var $search = $('.select2-container--open .select2-search__field')
      if (window.pinyinPro && $search.length > 0 && $search.val()) $search.trigger('input')
    })
  }

  if ($trim(params.term) === '') return data
  if (typeof data.text === 'undefined') return null

  // 匹配
  function _FN(item, s) {
    s = s.toLowerCase()
    if ((item.text || '').toLowerCase().indexOf(s) > -1 || (item.id || '').toLowerCase().indexOf(s) > -1) return true
    // v4.2
    if (window.pinyinPro) {
      var full = window.pinyinPro.pinyin(item.text, { toneType: 'none' }).replace(/\s+/g, '')
      if (full && full.toLowerCase().indexOf(s) > -1) return true
      var first = window.pinyinPro.pinyin(item.text, { pattern: 'first', toneType: 'none' }).replace(/\s+/g, '')
      return first && first.toLowerCase().indexOf(s) > -1
    }
    return false
  }

  if (data.children) {
    var ch = data.children.filter(function (item) {
      return _FN(item, params.term)
    })
    if (ch.length === 0) return null

    var data2 = $.extend({}, data, true)
    data2.children = ch
    return data2
  } else {
    if (_FN(data, params.term, data.element)) {
      return data
    }
  }

  return null
}

// 禁用按钮 N 秒（用在一些危险操作上）
var $countdownButton = function (btn, seconds) {
  seconds = seconds || 5
  var text = btn.attr('disabled', true).text()
  btn.text(text + ' (' + seconds + ')')
  var timer = setInterval(function () {
    if (--seconds === 0) {
      clearInterval(timer)
      btn.attr('disabled', false).text(text)
    } else {
      btn.text(text + ' (' + seconds + ')')
    }
  }, 1000)
}

// 加载状态条（单线程）
var $mp = {
  _timer: null,
  _mp: null,
  // 开始
  start: function (_parent) {
    if ($mp._timer || $mp._mp) {
      console.log('Element `$mp._mp` exists')
      return
    }
    $mp._timer = setTimeout(function () {
      $mp._mp = new Mprogress({ template: 3, start: true, parent: _parent || undefined })
    }, 600)
  },
  // 结束
  end: function () {
    if ($mp._timer) {
      clearTimeout($mp._timer)
      $mp._timer = null
    }
    if ($mp._mp) {
      $mp._mp.end()
      $mp._mp = null
    }
  },
  // 状态
  isStarted() {
    return $mp._timer || $mp._mp ? true : false
  },
}

var RBEMOJIS = {
  '赞': 'rb_zan.png',
  '握手': 'rb_woshou.png',
  '耶': 'rb_ye.png',
  '抱拳': 'rb_baoquan.png',
  'OK': 'rb_ok.png',
  '拍手': 'rb_paishou.png',
  '拜托': 'rb_baituo.png',
  '差评': 'rb_chaping.png',
  '微笑': 'rb_weixiao.png',
  '撇嘴': 'rb_piezui.png',
  '花痴': 'rb_huachi.png',
  '发呆': 'rb_fadai.png',
  '得意': 'rb_deyi.png',
  '大哭': 'rb_daku.png',
  '害羞': 'rb_haixiu.png',
  '闭嘴': 'rb_bizui.png',
  '睡着': 'rb_shuizhao.png',
  '敬礼': 'rb_jingli.png',
  '崇拜': 'rb_chongbai.png',
  '抱抱': 'rb_baobao.png',
  '忍住不哭': 'rb_renzhubuku.png',
  '尴尬': 'rb_ganga.png',
  '发怒': 'rb_fanu.png',
  '调皮': 'rb_tiaopi.png',
  '开心': 'rb_kaixin.png',
  '惊讶': 'rb_jingya.png',
  '呵呵': 'rb_hehe.png',
  '思考': 'rb_sikao.png',
  '哭笑不得': 'rb_kuxiaobude.png',
  '抓狂': 'rb_zhuakuang.png',
  '呕吐': 'rb_outu.png',
  '偷笑': 'rb_touxiao.png',
  '笑哭了': 'rb_xiaokule.png',
  '白眼': 'rb_baiyan.png',
  '傲慢': 'rb_aoman.png',
  '饥饿': 'rb_jie.png',
  '困': 'rb_kun.png',
  '吓': 'rb_xia.png',
  '流汗': 'rb_liuhan.png',
  '憨笑': 'rb_hanxiao.png',
  '悠闲': 'rb_youxian.png',
  '奋斗': 'rb_fendou.png',
  '咒骂': 'rb_zhouma.png',
  '疑问': 'rb_yiwen.png',
  '嘘': 'rb_xu.png',
  '晕': 'rb_yun.png',
  '惊恐': 'rb_jingkong.png',
  '衰': 'rb_shuai.png',
  '骷髅': 'rb_kulou.png',
  '敲打': 'rb_qiaoda.png',
  '再见': 'rb_zaijian.png',
  '无语': 'rb_wuyu.png',
  '抠鼻': 'rb_koubi.png',
  '鼓掌': 'rb_guzhang.png',
  '糗大了': 'rb_qiudale.png',
  '猥琐的笑': 'rb_weisuodexiao.png',
  '哼': 'rb_heng.png',
  '不爽': 'rb_bushuang.png',
  '打哈欠': 'rb_dahaqian.png',
  '鄙视': 'rb_bishi.png',
  '委屈': 'rb_weiqu.png',
  '安慰': 'rb_anwei.png',
  '坏笑': 'rb_huaixiao.png',
  '亲亲': 'rb_qinqin.png',
  '冷汗': 'rb_lenghan.png',
  '可怜': 'rb_kelian.png',
  '生病': 'rb_shengbing.png',
  '愉快': 'rb_yukuai.png',
  '幸灾乐祸': 'rb_xingzailehuo.png',
  '大便': 'rb_dabian.png',
  '干杯': 'rb_ganbei.png',
  '钱': 'rb_qian.png',
}
// 转换文字 emoji 为 img 标签
var $converEmoji = function (text) {
  var es = text.match(/\[(.+?)\]/g)
  if (!es) return text
  $(es).each(function () {
    var key = this.substr(1, this.length - 2)
    if (RBEMOJIS[key]) {
      var img = '<img class="emoji" src="' + rb.baseUrl + '/assets/img/emoji/' + RBEMOJIS[key] + '" title="' + key + '" />'
      text = text.replace(this, img)
    }
  })
  return text
}

// Use momentjs
var $moment = function (d) {
  if (!d || !window.moment) return null

  d = d.split('UTC')[0].trim()
  if (d.includes('年')) {
    if (d.includes('日')) {
      d = d.replace('年', '-').replace('月', '-').replace('日', '')
    } else if (d.includes('月')) {
      d = d.replace('年', '-').replace('月', '')
    } else {
      d = d.replace('年', '')
    }
  }
  return moment(d)
}

// 是否过期
var $expired = function (date, offset) {
  var m = $moment(date)
  if (offset) m.add(offset, 's')
  return m.isBefore(moment())
}

// 友好时间显示
var $fromNow = function (date) {
  var m = $moment(date)
  if (!m || !m.isValid()) return '-'

  var d = Math.abs(moment().diff(m)) / 1000 // s
  if (d < 60) return $L('刚刚')
  if (d >= 60 * 60 * 24 * 26) return $shortDate(date)
  return m.fromNow()
}

// 短日期显示（当年省略年份）
var $shortDate = function (date) {
  var m = $moment(date)
  if (!m || !m.isValid()) return ''
  var format = m.year() === moment().year() ? 'MM-DD HH:mm' : 'YYYY-MM-DD HH:mm'
  return m.format(format)
}

//  获取语言（PH_KEY）
var $L = function () {
  var args = arguments
  var lang = _getLang(args[0])
  if (args.length <= 1) return lang
  // 替换占位符 %s %d
  for (var i = 1; i < args.length; i++) lang = lang.replace(/%[sd]/, args[i])
  return lang
}
var _getLang = function (key) {
  var lang = (window._LANGBUNDLE || {})[key]
  if (!lang) {
    console.warn('Missing lang-key `' + key + '`')
    return key
  }
  return lang
}

// 加载地图脚本
// https://lbsyun.baidu.com/index.php?title=jspopularGL/guide/helloworld
var $useMap = function (cb, v3) {
  var _BMap = v3 ? window.BMap : window.BMapGL
  // JSAPI WebGL v1.0
  var apiUrl = 'https://api.map.baidu.com/api?v=1.0&type=webgl&ak=' + (rb._baiduMapAk || 'Z8YJOqCIysCGK0MsNJChsxPCWeWbqYXS') + '&callback=$useMap__callback'
  if (window._BMapSecurityConfig && window._BMapSecurityConfig.serviceHost) {
    apiUrl = window._BMapSecurityConfig.serviceHost + 'api?v=1.0&type=webgl&callback=$useMap__callback'
  }
  // JSAPI v3.0
  if (v3) apiUrl = apiUrl.replace('v=1.0&type=webgl&', 'v=3.0&')
  $useScript(apiUrl, cb, {
    jsonp: '$useMap__callback',
    check: function () {
      return _BMap
    },
  })
}

// ECharts 图表库
var $useEchart = function (cb) {
  $useScript('/assets/lib/charts/echarts.min.js?v=5.5.0', cb, {
    check: function () {
      return typeof echarts !== 'undefined'
    },
  })
}

// Mermaid 流程图
var $useMermaid = function (cb) {
  function _exposeMermaid() {
    if (typeof mermaid !== 'undefined') return
    if (typeof __esbuild_esm_mermaid_nm !== 'undefined') {
      // eslint-disable-next-line no-undef
      window.mermaid = __esbuild_esm_mermaid_nm.mermaid
      return
    }
    console.error('[Mermaid] Failed to load: mermaid is undefined after script load')
  }
  $useScript(
    '/assets/lib/charts/mermaid.min.js?v=12.3.0',
    function () {
      _exposeMermaid()
      typeof cb === 'function' && cb()
    },
    {
      check: function () {
        _exposeMermaid()
        return typeof mermaid !== 'undefined'
      },
    },
  )
}

// 剪切板
var $useClipboard = function (cb) {
  $useScript('/assets/lib/clipboard.min.js', cb, {
    check: function () {
      return typeof ClipboardJS !== 'undefined'
    },
  })
}

// 拼音
var $usePinyin = function (cb) {
  $useScript('/assets/lib/pinyin-pro.min.js?v=3.27.0', cb, {
    check: function () {
      return typeof pinyinPro !== 'undefined'
    },
  })
}

// 自动补全
var $useAutocomplete = function (cb) {
  $useScript('/assets/lib/bootstrap-autocomplete.min.js?v=2.3.7', cb, {
    check: function () {
      return !!jQuery.prototype.autoComplete
    },
  })
}

// Excel 导出
var $useXlsx = function (cb) {
  $useScript('/assets/lib/charts/xlsx.full.min.js', cb, {
    check: function () {
      return typeof XLSX !== 'undefined'
    },
  })
}

// 签名板
var $useSignPad = function (cb) {
  $useScript('/assets/lib/widget/signature_pad.umd.min.js', cb, {
    check: function () {
      return typeof SignaturePad !== 'undefined'
    },
  })
}

// 自动定位（有误差）
var $autoLocation = function (callback) {
  $useMap(function () {
    var geo = new window.BMapGL.Geolocation()
    geo.enableSDKLocation()
    geo.getCurrentPosition(function (e) {
      if (this.getStatus() === window.BMAP_STATUS_SUCCESS) {
        var geoc = new window.BMapGL.Geocoder()
        geoc.getLocation(e.point, function (r) {
          var v = {
            lat: e.latitude,
            lng: e.longitude,
            text: r ? r.address : null,
          }
          typeof callback === 'function' && callback(v)
        })
      } else {
        console.log('Geolocation failed :', this.getStatus())
      }
    })
  })
}

// Mask prefix `SYS `
var $isSysMask = function (label) {
  return label && (label.startsWith('SYS ') || label.contains('.SYS ') || label.contains('#SYS')) && location.href.indexOf('/admin/') === -1
}

// 分页计算
var $pages = function (tp, cp) {
  var mid = 3 // 中部连续页码数（含当前页，须为奇数）
  var half = (mid - 1) / 2
  var pages = []
  if (tp <= 8) {
    for (var i = 1; i <= tp; i++) pages.push(i)
    return pages
  }
  if (tp - cp <= mid) {
    pages.push(1)
    pages.push('.')
    for (var i = tp - mid; i <= tp; i++) pages.push(i)
    return pages
  }

  if (cp > tp) cp = tp
  if (cp <= half + 2) cp = half + 2 // 中部起点钳制在第2页
  var begin = cp - half,
    end = begin + mid
  if (begin < 1) begin = 1
  if (end > tp) end = tp
  if (begin > 1) pages.push(1)
  if (begin > 2) pages.push('.')
  for (var j = begin; j < end; j++) pages.push(j)
  if (end <= tp - 1) pages.push('.')
  if (end <= tp) pages.push(tp)
  return pages
}

// 格式化代码
var $formatCode = function (c, type) {
  if (window.prettier) {
    if (typeof c === 'object') c = JSON.stringify(c)
    if (window.code_formatter) return window.code_formatter(c, { type: type })

    try {
      return window.prettier.format(c, {
        parser: type || 'babel',
        plugins: window.prettierPlugins,
      })
    } catch (err) {
      console.log('Cannot format code (prettier) : ' + err)
      return c
    }
  }

  // v4.2
  if (type === 'json') {
    try {
      return JSON.stringify(typeof c === 'object' ? c : JSON.parse(c), null, 2)
    } catch (err) {
      if (rb.env === 'dev') console.log('Cannot format code : ' + err)
      // ignored
    }
  }
  return c
}

// 复制
function $clipboard(target, tips) {
  // 直接复制
  var _directCopy = function (text) {
    if (navigator.clipboard) {
      navigator.clipboard
        .writeText(text)
        .then(function () {
          tips && RbHighbar.success($L('已复制'))
        })
        .catch(function (err) {
          console.log('Cannot copy text :', err)
        })
    } else {
      var textarea = document.createElement('textarea')
      textarea.value = text
      document.body.appendChild(textarea)
      textarea.select()
      document.execCommand('copy')
      document.body.removeChild(textarea)
      tips && RbHighbar.success($L('已复制'))
    }
  }

  if (typeof target === 'string') {
    _directCopy(target)
    return
  }

  var $el = $(target)
  var text = $el.data('clipboard-text') || $el.text() || ''
  if (!window.ClipboardJS) {
    $useClipboard(function () {
      $clipboard(target, tips)
    })
    return
  }

  var title = $el.attr('title') || $L('点击复制')
  var $b = $el.attr('title', title).on('mouseleave', function () {
    $b.attr('data-original-title', title)
  })
  $b.tooltip({})

  new window.ClipboardJS($b[0], {
    text: function () {
      return text
    },
  })
    .on('success', function () {
      $b.attr('data-original-title', $L('已复制'))
      $b.tooltip('hide')
      setTimeout(function () {
        $b.tooltip('show')
      }, 20)
    })
    .on('error', function () {
      _directCopy(text)
    })
}

function $clipboard2(target, text) {
  var $el = $(target)
  text = text || $el.data('clipboard-text') || $el.val() || $el.text() || ''

  $clipboard(text)
  $el.addClass('copied-check')
  setTimeout(function () {
    $el.removeClass('copied-check')
  }, 1500)
}

// select2
function $select2OpenTemplateResult(res) {
  var $span = $('<span class="code-append"></span>').attr('title', res.text).text(res.text)
  if (res.id) {
    $(`<a title="${$L('在新页面打开')}"><i class="zmdi zmdi-open-in-new"></i></a>`)
      .appendTo($span)
      .on('mousedown', function (e) {
        $stopEvent(e, true)
        window.open(`${rb.baseUrl}/app/redirect?id=${res.id}&type=newtab`)
      })
  }
  return $span
}

// 菜单加搜索
function $dropdownMenuSearch($dd) {
  $dd = $($dd)
  $(`<div class="searchbox"><input placeholder="${$L('搜索')}" /></div>`)
    .prependTo($dd)
    .find('input')
    .on('input', function (e) {
      var q = $trim(e.target.value).toLowerCase()
      $setTimeout(
        function () {
          $dd.find('.dropdown-item').each(function () {
            var $item = $(this)
            var name = ($item.data('name') || $item.data('value') || $item.data('id') || '').toLowerCase()
            var text = $item.text().toLowerCase()
            var pinyin = ($item.data('pinyin') || '').toLowerCase()
            if (!q || name.contains(q) || text.contains(q) || pinyin.contains(q)) {
              $item.removeClass('hide')
            } else {
              $item.addClass('hide')
            }
          })
        },
        200,
        '$dropdownMenuSearch',
      )
    })
  // foucs
  $dd.parent().on('shown.bs.dropdown', function () {
    setTimeout(function () {
      $dd.find('input')[0].focus()
    }, 200)
  })
}

function $logRBAPI(id, type) {
  id && rb.isAdminUser && console.log('RBAPI ASSISTANT *' + (type || 'N') + '* :\n%c' + id, 'color:#e83e8c;font-size:16px;font-weight:bold;font-style:italic;')
}

// 获取实体元数据
function $fetchMetaInfo(name, cb) {
  $.get('/commons/metadata/meta-info?name=' + $encode(name), function (res) {
    if (res.error_code === 0) {
      typeof cb === 'function' && cb(res.data || {})
    } else {
      RbHighbar.error(res.error_msg)
    }
  })
}

// 同步获取数据
function $syncGet(url) {
  var _data
  $.ajax({
    type: 'GET',
    async: false,
    url: url,
    success: function (res) {
      _data = res
    },
  })
  return _data || {}
}

// 通知
function $showNotification(title, _onClick, _onShow) {
  var _Notification = window.Notification || window.mozNotification || window.webkitNotification
  if (_Notification) {
    if (_Notification.permission === 'granted') {
      var n = new _Notification(title, {
        body: window.rb.appName,
        icon: rb.baseUrl + '/assets/img/icon-256x256.png',
        tag: 'rbNotification44',
        renotify: true,
        silent: false,
        requireInteraction: true,
      })
      n.onshow = function () {
        typeof _onShow === 'function' && _onShow()
      }
      n.onclick = function () {
        typeof _onClick === 'function' && _onClick()
      }
      n.onclose = function () {}
      n.onerror = function () {}
    } else {
      _Notification.requestPermission()
    }
  }
}

// 搜索组件
var $initQuickSearch = function ($el, onSearch) {
  $el = $el || $('.input-search')

  var $btn = $el.find('.input-group-btn .btn').on('click', function () {
    typeof onSearch === 'function' && onSearch($('.input-search input').val())
  })
  var $input = $el.find('input').on('keydown', function (e) {
    if (e.which === 13) $btn.trigger('click')
  })
  $el.find('.btn-input-clear').on('click', function () {
    $input.val('')
    $btn.trigger('click')
    $input[0].focus()
  })

  var gs = $urlp('gs', location.hash)
  if (gs) {
    gs = $decode(gs)
    $input.val(gs)
  }
  return gs || null
}

// 顶部滚动
var $enableScrollTop = function () {
  var $top = $('.rb-scroll-top').on('click', function () {
    $('html,body').animate({ scrollTop: 0 }, 400)
  })
  $(window).on('scroll', function () {
    $setTimeout(
      function () {
        if ($(window).scrollTop() >= 61) $top.addClass('show')
        else $top.removeClass('show')
      },
      200,
      'rb-scroll-top-show',
    )
  })
}

// 不支持排序的字段
var UNSORT_FIELDTYPES = ['N2NREFERENCE', 'ANYREFERENCE', 'MULTISELECT', 'TAG', 'FILE', 'IMAGE', 'AVATAR', 'SIGN']

// 颜色
var RBCOLORS = ['#4285f4', '#34a853', '#6a70b8', '#009c95', '#ff6b35', '#ea4335', '#7500ea', '#eb2f96']

// for ECharts
var ECHART_AXIS_COLOR = '#ddd'
var ECHART_BASE = {
  grid: { left: 60, right: 30, top: 30, bottom: 30 },
  animation: window.__LAB_CHARTANIMATION || false,
  tooltip: {
    trigger: 'item',
    textStyle: {
      fontSize: 12,
      lineHeight: 1.2,
      color: '#333',
    },
    axisPointer: {
      type: 'line', // line, cross, shadow
      lineStyle: { color: ECHART_AXIS_COLOR },
      crossStyle: { color: ECHART_AXIS_COLOR },
      label: {
        color: '#222',
        backgroundColor: ECHART_AXIS_COLOR,
        padding: [7, 7, 5, 7],
      },
    },
    backgroundColor: '#fff',
    extraCssText: 'border-radius:0;box-shadow:0 0 6px 0 rgba(0, 0, 0, .1), 0 8px 10px 0 rgba(170, 182, 206, .2);',
    confine: true,
    position: 'top',
    borderWidth: 0,
    padding: [5, 10],
  },
  toolbox: {
    show: false,
  },
  textStyle: {
    fontFamily: '"Hiragina Sans GB", San Francisco, "Helvetica Neue", Helvetica, Arial, PingFangSC-Light, "WenQuanYi Micro Hei", "Microsoft YaHei UI", "Microsoft YaHei", sans-serif',
  },
  color: RBCOLORS,
}

/**
 * Modal 可拖动
 * @param {*} $modal
 * @param {*} option={keepPositionKey, containment} 记住上次位置的 Key 和 拖动范围
 */
function $modalDraggable($modal, option) {
  option = option || {}
  $($modal)
    .addClass('draggable-modal')
    .find('.modal-dialog')
    .draggable({
      handle: '.modal-header',
      containment: option.containment === false ? false : 'window',
      scroll: false,
      iframeFix: true,
      start: function () {
        $(this).css({
          right: 'unset',
          bottom: 'unset',
        })
      },
      stop: function (event, ui) {
        var left = ui.position.left
        var top = ui.position.top
        if (option.keepPositionKey) $storage.set(option.keepPositionKey, left + ',' + top)
      },
    })

  if (option.keepPositionKey) {
    var last = $storage.get(option.keepPositionKey)
    if (last) {
      last = last.split(',').map((v) => parseInt(v))
      $($modal)
        .find('.modal-dialog')
        .css({
          left: last[0],
          top: Math.max(-22, last[1]),
          right: 'unset',
          bottom: 'unset',
        })
    }
  }
}

// 输入提示
function $autoComplete($el, fieldKey, option) {
  option = option || {}
  function _FN() {
    var props = {
      bootstrapVersion: '4',
      noResultsText: '',
      minLength: 2,
      preventEnter: false,
      resolverSettings: {
        url: '/commons/search/suggest?e=' + fieldKey,
      },
      events: {
        searchPost: function (res) {
          var results = []
          res.data &&
            res.data.forEach((item) => {
              var text = typeof item === 'string' ? item : item.text || item.name
              if (!results.includes(text)) results.push(text)
            })
          return results
        },
      },
    }
    if (option.options) {
      props.resolver = 'custom'
      props.events.search = function (q, cb) {
        var res = []
        option.options.forEach(function (item) {
          var text = typeof item === 'string' ? item : item.text || item.name
          if (!q || text.toLowerCase().indexOf(q.toLowerCase()) > -1) res.push(item)
        })
        cb({ data: res })
      }
      props.minLength = 0
    }

    var c = $($el)
      .attr('autocomplete', 'off')
      .autoComplete(props)
      .on('autocomplete.select', (e, item) => {
        $stopEvent(e, true)
        typeof option.onSelect === 'function' && option.onSelect(item)
      })
      .on('autocomplete.dd.shown', function () {
        $(this).next('.bootstrap-autocomplete.dropdown-menu').addClass('auto-scroller')
      })

    if (option.options) {
      c.on('focus', function () {
        c.autoComplete('show')
      })
    }

    typeof option.onRender === 'function' && option.onRender(c)
  }

  $useAutocomplete(_FN)
}

// 打开记录详情页
// @see RbViewModal#openView
function $openView(id, e) {
  e && $stopEvent(e, true)
  if (typeof id === 'string') id = { id: id }

  // 任务/动态
  var _spec = id.id.startsWith('052-') || id.id.startsWith('054-') || id.id.startsWith('040-') || id.id.startsWith('041-')
  var _blank = location.href.indexOf('/chart-design') > -1

  if (window.RbViewModal && !_blank && !_spec) window.RbViewModal.create(id)
  else window.open(rb.baseUrl + '/app/redirect?id=' + id.id + '&type=newtab')
}

// Mermaid 图表渲染支持
var _mermaidCodeRenderer = function (token) {
  var text, lang
  if (typeof token === 'object' && token !== null) {
    text = token.text
    lang = token.lang
  } else {
    text = arguments[0]
    lang = arguments[1]
  }
  if (lang === 'mermaid') return '<div class="mermaid-to-render">' + text + '</div>'
  return false
}
if (typeof marked !== 'undefined') {
  marked.use({
    renderer: {
      code: _mermaidCodeRenderer,
      heading({ tokens, depth }) {
        var text = this.parser.parseInline(tokens)
        var id = text
          .replace(/<[^>]+>/g, '')
          .replace(/[^\w\u4e00-\u9fa5\s-]/g, '')
          .trim()
          .replace(/[\s-]+/g, '-')
        return `<h${depth} id="${id}">${text}</h${depth}>`
      },
    },
  })
}

// 懒加载 mermaid 并渲染
function $renderMermaid($container) {
  if (!$container || !$container.length) $container = $(document)

  function doRender() {
    var $nodes = $container.find('.mermaid-to-render')
    if ($nodes.length === 0) return
    if (typeof mermaid === 'undefined') return

    // eslint-disable-next-line no-undef
    mermaid.initialize({
      securityLevel: 'loose',
      startOnLoad: false,
      theme: 'neutral',
      flowchart: {
        curve: 'basis',
        padding: 20,
        nodeSpacing: 80,
        rankSpacing: 100,
      },
    })
    var nodes = []
    $nodes.each(function () {
      var $node = $(this)
      $node.removeClass('mermaid-to-render').addClass('mermaid')
      nodes.push($node[0])
    })
    // eslint-disable-next-line no-undef
    mermaid.run({ nodes: nodes }).catch(function (err) {
      console.error('Mermaid render error:', err)
    })
  }

  $useMermaid(doRender)
}

function $saltText(text) {
  var _d = new Date()
  var _salt = 'iloverb' + _d.getUTCFullYear() + ('0' + (_d.getUTCMonth() + 1)).slice(-2) + ('0' + _d.getUTCDate()).slice(-2)
  // eslint-disable-next-line no-undef
  return sha256(sha256(text) + _salt)
}

function $showFireworks(c) {
  var container = document.createElement('div')
  container.className = 'rb-fireworks'
  c = c || document.body
  c.appendChild(container)

  var colors = ['#fe5281', '#a928bf', '#474efe', '#4285f4', '#ffc107', '#4caf50', '#ff5722']
  var burstCount = 3
  var particlesPerBurst = 24

  for (var b = 0; b < burstCount; b++) {
    ;(function (b) {
      var cx = 20 + Math.random() * 60
      var cy = 15 + Math.random() * 50
      var delay = b * 200

      setTimeout(function () {
        for (var i = 0; i < particlesPerBurst; i++) {
          var p = document.createElement('div')
          p.className = 'rb-firework-spark'
          var angle = (Math.PI * 2 * i) / particlesPerBurst + (Math.random() - 0.5) * 0.3
          var dist = 50 + Math.random() * 90
          var color = colors[Math.floor(Math.random() * colors.length)]
          p.style.left = cx + '%'
          p.style.top = cy + '%'
          p.style.setProperty('--dx', Math.cos(angle) * dist + 'px')
          p.style.setProperty('--dy', Math.sin(angle) * dist + 'px')
          p.style.backgroundColor = color
          p.style.boxShadow = '0 0 6px ' + color
          container.appendChild(p)
        }
      }, delay)
    })(b)
  }

  setTimeout(function () {
    container.remove()
  }, 1800)
}

// 长按（触屏，事件委托）。callback(this 为命中元素)，长按后自动抑制随后的 click
var $onLongPress = function (el, selector, callback, delay) {
  var timer = null
  var start = null
  var fired = false
  $(el)
    .on('touchstart', selector, function (e) {
      var t = e.originalEvent.touches[0]
      var self = this
      start = { x: t.clientX, y: t.clientY }
      fired = false
      timer = setTimeout(function () {
        timer = null
        fired = true
        callback.call(self, e)
      }, delay || 500)
    })
    .on('touchmove', selector, function (e) {
      if (!timer) return
      var t = e.originalEvent.touches[0]
      if (Math.abs(t.clientX - start.x) > 10 || Math.abs(t.clientY - start.y) > 10) {
        clearTimeout(timer)
        timer = null
      }
    })
    .on('touchend touchcancel', selector, function () {
      if (timer) {
        clearTimeout(timer)
        timer = null
      }
    })
    .on('click', selector, function (e) {
      if (fired) {
        fired = false
        $stopEvent(e, true)
      }
    })
}
