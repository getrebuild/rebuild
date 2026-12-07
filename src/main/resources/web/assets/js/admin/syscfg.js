/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// 系统参数设置
// 公共部分

$(document).ready(() => {
  // title 不支持 HTML，含 MD 转换的说明转纯文本用于悬浮提示，原文保留给编辑模式
  $('.syscfg tr[title]').each(function () {
    const $tr = $(this)
    const title = $tr.attr('title')
    if (/<[a-z/][^>]*>/i.test(title)) {
      $tr.attr('data-form-text', title)
      $tr.attr(
        'title',
        $('<div>')
          .html(title.replace(/<br\s*\/?>/gi, '\n'))
          .text()
          .trim(),
      )
    }
  })

  $('.card-header .J_edit').on('click', (e) => {
    $stopEvent(e, true)
    enableEditMode()

    $('.card-header .J_edit').addClass('hide')
    $('.card-header .J_save').removeClass('hide')
  })

  $('.edit-footer>.btn-link').on('click', () => location.reload())
  $('.edit-footer>.btn-primary:eq(0), .edit-footer>.btn-group>.btn-primary:eq(0), .card-header .J_save').on('click', (e) => {
    $stopEvent(e, true)
    post(__data)
  })

  $('.edit-footer .J_clear').on('click', (e) => {
    $stopEvent(e, true)
    RbAlert.create($L('确定要清空配置吗？'), {
      onConfirm: function () {
        post({ __clear__: true })
      },
      type: 'danger',
    })
  })

  $('a[data-clipboard-text]').each((idx, item) => $clipboard(item))

  let rbam = 'https://getrebuild.com/js/_market/'
  $getScript(rbam + 'rebuild-market.min.js?v=1.1', () => {
    $('<link/>', {
      rel: 'stylesheet',
      type: 'text/css',
      href: rbam + 'rebuild-market.min.css?v=1.1',
    }).appendTo('head')
    typeof window.evalMarket === 'function' && window.evalMarket($('a[data-sn]').data('sn'), { ...window.rb })
  })
})

const __data = {}
const changeValue = function (e) {
  const name = e.target.name
  __data[name] = (e.target.value || '').trim()
}

// 激活编辑模式
const enableEditMode = function () {
  $('.syscfg table td[data-id]').each(function () {
    const $item = $(this)
    const name = $item.data('id')
    const value = $item.data('value')
    const optional = $item.data('optional')
    const formText = $item.data('form-text') || $item.closest('tr').data('form-text') || $item.closest('tr').attr('title')
    const inputType = $item.data('input-type')

    let c = useEditComp(name, value)
    if (!c) c = <input type={`${inputType || 'text'}`} className="form-control form-control-sm" />

    renderRbcomp(
      <RF>
        {React.cloneElement(c, { name: name, onChange: changeValue, defaultValue: value, placeholder: optional ? $L('选填') : null })}
        {formText && <p className="form-text" dangerouslySetInnerHTML={{ __html: formText }} />}
      </RF>,
      $item,
    )
  })

  $('.syscfg').addClass('edit')
}

// 提交
const post = function (data) {
  for (let name in data) {
    if (!data[name]) {
      const $field = $(`.syscfg td[data-id=${name}]`)
      if ($field.length === 0 || $field.data('optional')) continue // 可选值

      const $c = $field.prev().clone()
      $c.find('p').remove()

      // `submail.html`
      if ($('.email-set')[0]) {
        if ($('.email-set').hasClass('smtp')) $c.find('.smtp-hide').remove()
        else $c.find('.smtp-show').remove()
      }

      RbHighbar.create($L('%s不能为空', $c.text()))
      return false
    }
  }
  if (!(data = postBefore(data))) return false

  const $btn = $('.edit-footer>.btn-primary, .card-header .J_save').button('loading')
  $.post(location.href, JSON.stringify(data), (res) => {
    $btn.button('reset')
    if (res.error_code === 0) location.reload()
    else RbHighbar.error(res.error_msg)
  })
}

// 复写-指定编辑控件
// eslint-disable-next-line no-unused-vars
var useEditComp = function (name, value) {
  return null
}

// 复写-保存前检查
var postBefore = function (data) {
  return data
}
