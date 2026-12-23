/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

// 图表基类
class BaseChart extends React.Component {
  constructor(props) {
    super(props)
    this.state = { ...props }
  }

  render() {
    let showSource = !this.props.builtin
    let showFilter = !this.props.builtin
    if (this.props.id === '017-9000000000000007' || this.props.id === '017-9000000000000002' || this.props.id === '017-9000000000000001') showSource = true
    if (this.props.type === 'HeadingText' || this.props.type === 'EmbedFrame') showFilter = false

    const opActions = (
      <div className="chart-oper">
        {showFilter && (
          <a title={$L('过滤条件')} className="J_chart-filter" onClick={() => this.showChartFilter()}>
            <i className="mdi mdi-filter" />
          </a>
        )}
        {showSource && (
          <a title={$L('查看来源数据')} href={`${rb.baseUrl}/dashboard/view-chart-source?id=${this.props.id}`} target="_blank" className="J_source">
            <i className="zmdi zmdi-rss" />
          </a>
        )}
        <a title={$L('刷新')} onClick={() => this.loadChartData()}>
          <i className="zmdi zmdi-refresh" />
        </a>
        <a className="d-none d-md-inline-block J_fullscreen" title={$L('全屏')} onClick={() => this.toggleFullscreen()}>
          <i className={`zmdi zmdi-${this.state.fullscreen ? 'fullscreen-exit' : 'fullscreen'}`} />
        </a>
        <a className="d-none d-md-inline-block J_mores" data-toggle="dropdown">
          <i className="icon zmdi zmdi-more-vert" style={{ width: 16 }} />
        </a>
        <div className="dropdown-menu dropdown-menu-right dropdown-menu-sm">
          {this.props.isManageable && !this.props.builtin && (
            <a className="dropdown-item J_chart-edit" href={`${rb.baseUrl}/dashboard/chart-design?id=${this.props.id}`}>
              {$L('编辑')}
            </a>
          )}
          {this.props.editable && (
            <a className="dropdown-item" onClick={() => this.remove()}>
              {$L('移除')}
            </a>
          )}
          <a className="dropdown-item J_export" onClick={() => this.export()}>
            {$L('导出')}
          </a>
        </div>
      </div>
    )

    return (
      <div
        className={`chart-box ${this.props.type} ${this.state.useBgcolor && `gradient-bg gradient-bg-${this.state.useBgcolor}`} ${this.props.type === 'DATALIST2' && 'DataList'}`}
        ref={(c) => (this._$box = c)}>
        <div className="chart-head">
          <div className="chart-title text-truncate">{this.state.title}</div>
          {opActions}
        </div>
        <div ref={(c) => (this._$body = c)} className={`chart-body rb-loading ${!this.state.chartdata && 'rb-loading-active'}`}>
          {this.state.chartdata || <RbSpinner />}
        </div>
      </div>
    )
  }

  componentDidMount() {
    this.loadChartData()
  }

  componentWillUnmount() {
    if (this._echarts) this._echarts.dispose()
  }

  showChartFilter() {
    if (this._ChartFilter) {
      this._ChartFilter.show()
    } else {
      const that = this
      const config = this.props.config || {}
      renderRbcomp(
        <AdvFilter
          title={$L('图表过滤条件')}
          entity={config.entity}
          filter={config.filter}
          onConfirm={(s) => {
            that._ChartFilter__data = s
            that.loadChartData()
          }}
          inModal
          canNoFilters
        />,
        function () {
          that._ChartFilter = this
        },
      )
    }
  }

  loadChartData(notClear) {
    if (notClear !== true) this.setState({ chartdata: null })

    const conf = this.state.config || {}
    conf.extconfig = {
      ...conf.extconfig,
      dash_filter_user: window.dash_filter_user || null,
      dash_filter_date: window.dash_filter_date || null,
      dash_filter_custom: window.dash_filter_custom || null,
    }
    // 优先级高
    if (this._ChartFilter__data) conf.extconfig.chart_filter = this._ChartFilter__data

    $.post(this.buildDataUrl(), JSON.stringify(conf), (res) => {
      if (this._echarts) this._echarts.dispose()

      if (res.error_code === 0) {
        this.renderChart(res.data)
        // v4.2
        res.data._renderOption && res.data._renderOption.useBgcolor && this.setState({ useBgcolor: res.data._renderOption.useBgcolor })
      } else {
        this.renderError(res.error_msg)
      }
    })
  }

  buildDataUrl() {
    return `${this.state.id ? '/dashboard/chart-data' : '/dashboard/chart-preview'}?id=${this.state.id || ''}`
  }

  resize() {
    if (this._echarts) {
      $setTimeout(() => this._echarts.resize(), 400, `resize-chart-${this.state.id}`)
    }
  }

  toggleFullscreen(forceFullscreen) {
    const is = forceFullscreen === true ? true : !this.state.fullscreen
    this.setState({ fullscreen: is }, () => {
      // in Dashboard
      const $stack = $('.chart-grid>.grid-stack')
      if (!$stack[0]) {
        // in DataList
        const $wrap = $(this._$box).parent()
        $wrap.toggleClass('fullscreen')
        this.resize()
        return
      }

      const $boxParent = $(this._$box).parents('.grid-stack-item')
      if (this.state.fullscreen) {
        BaseChart.currentFullscreen = this
        if (!this.__chartStackHeight) this.__chartStackHeight = $stack.height()

        $boxParent.addClass('fullscreen')
        let height = $(window).height() - ($(document.body).hasClass('fullscreen') ? 75 : 135)
        if (rb.shareKey) height += 95 // v4.2:in share
        height -= $('.announcement-wrapper').height() || 0
        $stack.css({ height: Math.max(height, 300), overflow: 'hidden' })
      } else {
        $boxParent.removeClass('fullscreen')
        $stack.css({ height: this.__chartStackHeight, overflow: 'unset' })

        BaseChart.currentFullscreen = null
        this.__chartStackHeight = 1
      }
      this.resize()
    })
  }

  remove() {
    const that = this
    RbAlert.create($L('确认移除此图表？'), {
      confirm: function () {
        if (window.gridstack) window.gridstack.removeWidget($(that._$box).parent().parent())
        else if (window.chart_remove) window.chart_remove($(that._$box))
        this.hide()
      },
    })
  }

  export() {
    if (this._echarts) {
      const base64 = this._echarts.getDataURL({
        type: 'png',
        pixelRatio: 2,
        backgroundColor: '#fff',
      })

      const $a = document.createElement('a')
      $a.href = base64
      $a.download = `${this.state.title}.png`
      $a.click()
    } else {
      const table = $(this._$body).find('table.table')[0]
      if (table) this.exportTable(table)
      else RbHighbar.createl('该图表暂不支持导出')
    }
  }

  exportTable(table) {
    const _rmLinks = function (table, a, b) {
      $(table)
        .find('a')
        .each(function () {
          $(this)
            .attr(a, `${$(this).attr(b)}`)
            .removeAttr(b)
        })
    }

    const name = `${this.state.title}.xls`
    $useXlsx(() => {
      // RM
      _rmLinks(table, '__href', 'href')
      // export
      // https://docs.sheetjs.com/docs/api/utilities/html#html-table-input
      // https://docs.sheetjs.com/docs/api/write-options
      const wb = window.XLSX.utils.table_to_book(table, { raw: true, wrapText: true })
      window.XLSX.writeFile(wb, name, {
        cellStyles: true, // Pro 支持?
      })
      // RE
      setTimeout(() => _rmLinks(table, 'href', '__href'), 201)
    })
  }

  renderError(error, cb) {
    this.setState({ chartdata: <div className="chart-undata must-center text-uppercase">{error || $L('加载失败')}</div> }, cb)
  }

  renderChart(data) {
    this.setState({ chartdata: <div>{JSON.stringify(data)}</div> })
  }

  // 当前全屏 CHART
  static currentFullscreen = null
}

// 指标卡
class ChartIndex extends BaseChart {
  constructor(props) {
    super(props)
    this.label = this.state.title
    this.state.title = null
  }

  renderChart(data) {
    const showGrowthRate = data._renderOption && data._renderOption.showGrowthRate
    const useColor = data._renderOption ? data._renderOption.useColor : null
    const dataColors = data._renderOption ? data._renderOption.dataColors : null
    const icon = data._renderOption ? data._renderOption.useIcon : null
    const style2 = { color: (dataColors && dataColors[0]) || useColor || null }
    const style2b = { color: (dataColors && dataColors[1]) || useColor || null }
    const _index = data.index

    let clazz2, rate2
    if (_index.label2) {
      const N1 = parseFloat(_index.data)
      const N2 = parseFloat(_index.data2)
      clazz2 = N1 >= N2 ? 'ge' : 'le'
      // eslint-disable-next-line eqeqeq
      if (N2 == 0) {
        rate2 = '100.00%'
      } else {
        rate2 = (((N1 - N2) * 1.0) / N2) * 100
        rate2 = `${Math.abs(rate2).toFixed(2)}%`
      }
    }

    const chartdata = (
      <div className="chart index" ref={(c) => (this._$chart = c)}>
        <div className="data-item must-center text-truncate w-auto">
          <table>
            <tbody>
              <tr>
                {icon && (
                  <td className="icon43">
                    <i className={` mdi ${icon}`} style={style2} />
                  </td>
                )}
                <td className="index43">
                  <p style={style2}>{_index.label || this.label}</p>
                  <strong style={style2}>
                    <a
                      title={$L('查看来源数据')}
                      href={window.render_preview_chart ? null : `${rb.baseUrl}/dashboard/view-chart-source?id=${this.props.id}&axis=N1`}
                      target={window.render_preview_chart ? null : '_blank'}>
                      {formatThousands(_index.data, _index.dataFlag)}
                    </a>
                  </strong>
                  {showGrowthRate && clazz2 && <span className={clazz2}>{rate2}</span>}

                  {_index.label2 && (
                    <div className="index43-with">
                      <p style={style2b}>{_index.label2}</p>
                      <strong style={style2b}>
                        <a
                          title={$L('查看来源数据')}
                          href={window.render_preview_chart ? null : `${rb.baseUrl}/dashboard/view-chart-source?id=${this.props.id}&axis=N2`}
                          target={window.render_preview_chart ? null : '_blank'}>
                          {formatThousands(_index.data2, _index.dataFlag2)}
                        </a>
                      </strong>
                    </div>
                  )}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    )

    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => this.resize(1))
  }

  resize(delay) {
    $setTimeout(
      () => {
        const ch = $(this._$chart).height()
        const zoom = ch > 100 ? (ch > 330 ? 2 : 1.3) : 1
        $(this._$chart).find('strong').css('zoom', zoom)
        $(this._$chart).find('.icon43').css('zoom', zoom)
      },
      delay || 200,
      `resize-chart-${this.props.id}`,
    )
  }
}

// 统计表
class ChartTable extends BaseChart {
  renderChart(data) {
    if (!data.html) {
      this.renderError($L('暂无数据'))
      return
    }

    const chartdata = (
      <div className="chart ctable table-header-fixed2">
        <div dangerouslySetInnerHTML={{ __html: data.html }} />
      </div>
    )

    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      const $tb = $(this._$body)
      $tb
        .find('.ctable')
        .css('height', $tb.height() - 20)
        .perfectScrollbar()

      try {
        $tb.find('table').tableCellsSelection()
      } catch (ignored) {
        // 未引入
      }

      // a _blank
      $tb.find('tbody td>a').each(function () {
        const $a = $(this)
        let url = $a.attr('href') || ''
        let id = $urlp('id', `?${url.split('?')[1]}`)
        id && $a.on('click', (e) => $openView(id, e))
      })

      this._$tb = $tb
    })
  }

  resize() {
    $setTimeout(
      () => {
        if (this._$tb) this._$tb.find('.ctable').css('height', this._$tb.height() - 20)
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }
}

// 可用调色板
const COLOR_PALETTES = {
  shine: ['#c12e34', '#e6b600', '#0098d9', '#2b821d', '#005eaa', '#339ca8', '#cda819', '#32a487'],
  techblue: ['#3a5897', '#007bb6', '#7094db', '#0080ff', '#b3b3ff', '#00bdec', '#33ccff', '#ccddff', '#eeeeee'],
  mint: ['#8aedd5', '#93bc9e', '#cef1db', '#7fe579', '#a6d7c2', '#bef0bb', '#99e2vb', '#94f8a8', '#7de5b8', '#4dfb70'],
  fruit: ['#ffcb6a', '#ffa850', '#ffe2c4', '#e5834e', '#ffb081', '#f7826e', '#faac9e', '#fcd5cf'],
  sakura: ['#e52c3c', '#f7b1ab', '#fa506c', '#f59288', '#f8c4d8', '#e54f5c', '#f06d5c', '#e54f80', '#f29c9f', '#eeb5b7'],
  jazz: ['#e9e0d1', '#91a398', '#33605a', '#070001', '#68462b', '#58a79c', '#abd3ce', '#eef6f5'],
  wonderland: ['#4ea397', '#22c3aa', '#7bd9a5', '#d0648a', '#f58db2', '#f2b3c9'],
  westeros: ['#516b91', '#59c4e6', '#edafda', '#93b7e3', '#a5e7f0', '#cbb0e3'],
  infographic: ['#c1232b', '#27727b', '#fcce10', '#e87c25', '#b5c334', '#fe8463', '#9bca63', '#fad860', '#f3a43b', '#60c0dd', '#d7504b', '#c6e579', '#f4e001', '#f0805a', '#26c0c0'],
  macarons: ['#2ec7c9', '#b6a2de', '#5ab1ef', '#ffb980', '#d87a80', '#8d98b3', '#e5cf0d', '#97b552', '#95706d', '#dc69aa', '#07a2a4', '#9a7fd1', '#588dd5', '#f5994e', '#c05050', '#59678c', '#c9ab00'],
}

// 图表类型图标
const CHART_TYPE_ICONS = {
  TABLE: 'mdi-view-module-outline',
  INDEX: 'mdi-counter',
  LINE: 'mdi-chart-line',
  BAR: 'mdi-chart-bar',
  BAR2: 'mdi-chart-bar-stacked',
  BAR3: 'mdi-chart-timeline-variant',
  PARETO: 'mdi-chart-multiple',
  PIE: 'mdi-chart-pie',
  FUNNEL: 'mdi-filter-variant',
  TREEMAP: 'mdi-view-dashboard-outline',
  RADAR: 'mdi-radar',
  SCATTER: 'mdi-chart-scatter-plot',
  DOLOR: 'mdi-cloud-outline',
  CNMAP: 'mdi-map-outline',
  DATALIST2: 'mdi-view-list-outline',
  DataList: 'mdi-view-list-outline',
  BARNEGATIVE: 'mdi-chart-bar',
  SUNBURST: 'mdi-chart-donut',
  RANK: 'mdi-trophy-variant',
}

const ECHART_AXIS_LABEL = {
  textStyle: {
    color: '#555',
    fontSize: 12,
    fontWeight: '400',
  },
}

const ECHART_MARK_LINE2 = function (showLabel = false, unitFlag, avgValue, avgAxis = 'yAxis') {
  const data = [{ type: 'average', name: $L('均线') }]
  if (avgValue !== null && avgValue !== undefined) {
    data.splice(0, 1, { [avgAxis]: avgValue, name: $L('均线') })
  }
  return {
    data,
    symbol: 'none',
    silent: true,
    emphasis: { disabled: true },
    label: {
      show: showLabel,
      formatter: function (o) {
        return formatThousands(o.value, unitFlag)
      },
    },
  }
}

const ECHART_VALUE_LABEL2 = function (dataFlags = []) {
  return {
    show: true,
    formatter: function (a) {
      return formatThousands(a.data, dataFlags[a.seriesIndex])
    },
  }
}

const ECHART_TOOLTIP_FORMATTER = function (i, dataFlags = []) {
  if (!Array.isArray(i)) i = [i] // Object > Array
  const tooltip = [`<b>${i[0].name}</b>`]
  i.forEach((a) => {
    tooltip.push(`${a.marker} ${a.seriesName} : ${formatThousands(a.value, dataFlags[a.seriesIndex])}`)
  })
  return tooltip.join('<br>')
}

// 应用图表颜色
const _applyChartColors = function (option, renderOption) {
  const themeStyle = renderOption ? renderOption.themeStyle : null
  if (themeStyle && COLOR_PALETTES[themeStyle]) option.color = COLOR_PALETTES[themeStyle]

  // 应用数值颜色
  let dataColors = renderOption && renderOption.dataColors
  if (!dataColors || !dataColors.some((c) => c)) return
  const baseColors = option.color || RBCOLORS
  option.color = baseColors.map((c, i) => dataColors[i] || c)
}

// 图例
// vertical = 是否竖排
const ECHART_LEGEND = function (vertical) {
  let style = {
    type: 'plain',
    orient: 'horizontal',
    top: 10,
    right: 0,
    padding: 0,
    textStyle: { fontSize: 12 },
  }
  if (vertical) {
    style = {
      ...style,
      type: 'scroll',
      orient: 'vertical',
    }
  }
  return style
}

// K=千 M=百万 B=亿
const shortNumber = function (num) {
  if (rb.locale === 'zh_CN') {
    if (num > 100000000 || num < -100000000) return (num / 100000000).toFixed(1) + '亿'
    else if (num > 1000000 || num < -1000000) return (num / 1000000).toFixed(1) + '百万'
    else if (num > 10000 || num < -10000) return (num / 10000).toFixed(1) + '万'
    return num
  }
  if (num > 100000000 || num < -100000000) return (num / 100000000).toFixed(1) + 'B'
  else if (num > 1000000 || num < -1000000) return (num / 1000000).toFixed(1) + 'M'
  else if (num > 10000 || num < -10000) return (num / 1000).toFixed(1) + 'K'
  return num
}

// 千分位
const formatThousands = function (num, flag) {
  if (flag === '0:0') flag = null // Unset
  num += '' // string
  let n = num
  // v3.9 unit
  let flagUnit = ''
  if (flag) {
    const flags = flag.split(':')
    flag = flags[0] === '0' ? null : flags[0]

    let unit = ~~flags[1]
    if (unit && unit > 0) {
      let scale = 0
      if (num && num.includes('.')) scale = num.split('.')[1].length
      n = (parseFloat(n) / unit).toFixed(scale)
      flagUnit = _FLAG_UNITS()[unit + ''] || ''
    }
  }

  if (Math.abs(~~n) > 1000) {
    const nd = (n + '').split('.')
    nd[0] = nd[0].replace(/\d{1,3}(?=(\d{3})+$)/g, '$&,')
    n = nd.join('.')
  }

  // v3.2.1
  if (flag === '%') n += '%' + flagUnit
  else if (flag && flag.includes('%s')) n = flag.replace('%s', n) + flagUnit
  else if (flag) n = `${flag} ${n}` + flagUnit
  else if (flagUnit) n += flagUnit
  return n
}
let _FLAG_UNITS_c
const _FLAG_UNITS = () => {
  if (_FLAG_UNITS_c) return _FLAG_UNITS_c
  let c = {
    '1000': $L('千'),
    '10000': $L('万'),
    '100000': $L('十万'),
    '1000000': $L('百万'),
    '10000000': $L('千万'),
    '100000000': $L('亿'),
  }
  _FLAG_UNITS_c = c
  return c
}

// 多轴显示
const reOptionMutliYAxis = function (option) {
  const yAxisBase = option.yAxis
  const yAxisMutli = []
  for (let i = 0; i < option.series.length; i++) {
    let c = $clone(yAxisBase)
    if (i > 0) {
      c.position = 'right'
      c.offset = i * 45 - 45
    }
    c.axisLabel.textStyle.color = option.color[i] || ECHART_AXIS_COLOR
    // c.axisLine = { show: true, lineStyle: { color: option.color[i] || ECHART_AXIS_COLOR } }
    option.series[i].yAxisIndex = i
    yAxisMutli.push(c)
  }
  option.yAxis = yAxisMutli
  option.grid.right = 60 + (option.series.length - 2) * 45
}

const renderEChart = function (option, $target) {
  $target = document.getElementById($target)
  const c = echarts.init($target, 'light', {
    renderer: navigator.userAgent.match(/(iPhone|iPod|Android|ios|SymbianOS)/i) ? 'svg' : 'canvas',
  })
  // v4.2 禁用右键
  $target.addEventListener('contextmenu', function (e) {
    e.preventDefault()
  })
  if (rb.env === 'dev') console.log(JSON.stringify(option))
  c.setOption(option)
  return c
}

// 折线图
class ChartLine extends BaseChart {
  renderChart(data) {
    if (data.xAxis.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-line-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart line" id={elid} /> }, () => {
      const showGrid = data._renderOption && data._renderOption.showGrid
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const showLegend = data._renderOption && data._renderOption.showLegend
      const showMutliYAxis = data._renderOption && data._renderOption.showMutliYAxis
      const showAreaColor = data._renderOption && data._renderOption.showAreaColor
      const dataFlags = data._renderOption.dataFlags || []
      const avgValues = data._renderOption.avgValues || []
      const showMarkLine = data._renderOption ? data._renderOption.showMarkLine : null
      const labelRotate = data._renderOption ? data._renderOption.labelRotate : null

      for (let i = 0; i < data.yyyAxis.length; i++) {
        const yAxis = data.yyyAxis[i]
        yAxis.type = 'line'
        yAxis.smooth = true
        yAxis.lineStyle = { width: 3 }
        yAxis.itemStyle = {
          normal: { borderWidth: 2 },
          emphasis: { borderWidth: 6 },
        }
        if (showAreaColor) yAxis.areaStyle = { opacity: 0.2 }
        if (showNumerical) yAxis.label = ECHART_VALUE_LABEL2(dataFlags)
        yAxis.cursor = 'default'
        if (showMarkLine) yAxis.markLine = ECHART_MARK_LINE2(showNumerical, dataFlags[i], avgValues[i])
        data.yyyAxis[i] = yAxis
      }

      const option = {
        ...$clone(ECHART_BASE),
        xAxis: {
          type: 'category',
          data: data.xAxis,
          axisLabel: { ...ECHART_AXIS_LABEL },
          axisLine: {
            lineStyle: { color: ECHART_AXIS_COLOR },
          },
        },
        yAxis: {
          type: 'value',
          splitLine: { show: showGrid, lineStyle: { color: ECHART_AXIS_COLOR } },
          axisLabel: {
            ...ECHART_AXIS_LABEL,
            formatter: shortNumber,
          },
          axisLine: {
            lineStyle: { color: ECHART_AXIS_COLOR, width: showGrid ? 1 : 0 },
          },
        },
        series: data.yyyAxis,
      }
      option.tooltip.trigger = 'axis'
      option.tooltip.formatter = (a) => ECHART_TOOLTIP_FORMATTER(a, dataFlags)
      if (showLegend) {
        option.legend = ECHART_LEGEND()
        option.grid.top = 50
      }
      if (showMarkLine) option.grid.right = 60
      _applyChartColors(option, data._renderOption)
      if (showMutliYAxis && option.series.length > 1) reOptionMutliYAxis(option)
      // v4.3
      if (labelRotate) {
        option.xAxis.axisLabel.rotate = 45
        option.xAxis.axisLabel.interval = 0
        option.grid.bottom = 60
      }

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(option, this), elid)
    })
  }
}

// 柱状图
class ChartBar extends BaseChart {
  renderChart(data) {
    if (data.xAxis.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-bar-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart bar" id={elid} /> }, () => {
      const showGrid = data._renderOption && data._renderOption.showGrid
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const showLegend = data._renderOption && data._renderOption.showLegend
      const showHorizontal = data._renderOption && data._renderOption.showHorizontal // v3.7
      const showMutliYAxis = data._renderOption && data._renderOption.showMutliYAxis // v3.7
      const dataFlags = data._renderOption.dataFlags || [] // 小数符号
      const avgValues = data._renderOption.avgValues || []
      const showMarkLine = data._renderOption ? data._renderOption.showMarkLine : null
      const labelRotate = data._renderOption ? data._renderOption.labelRotate : null

      for (let i = 0; i < data.yyyAxis.length; i++) {
        const yAxis = data.yyyAxis[i]
        yAxis.type = 'bar'
        if (showNumerical) yAxis.label = ECHART_VALUE_LABEL2(dataFlags)
        yAxis.cursor = 'default'
        // v3.7
        if (this._stack) {
          yAxis.stack = 'a'
        } else if (this._overLine && i > 0) {
          yAxis.type = 'line'
          yAxis.smooth = true
          yAxis.lineStyle = { width: 3 }
        }
        if (showMarkLine) yAxis.markLine = ECHART_MARK_LINE2(showNumerical, dataFlags[i], avgValues[i], showHorizontal ? 'xAxis' : 'yAxis')
        data.yyyAxis[i] = yAxis
      }

      const option = {
        ...$clone(ECHART_BASE),
        xAxis: {
          type: showHorizontal ? 'value' : 'category',
          data: showHorizontal ? null : data.xAxis,
          axisLabel: { ...ECHART_AXIS_LABEL },
          axisLine: {
            lineStyle: { color: ECHART_AXIS_COLOR },
          },
        },
        yAxis: {
          type: showHorizontal ? 'category' : 'value',
          data: showHorizontal ? data.xAxis : null,
          splitLine: { show: showGrid, lineStyle: { color: ECHART_AXIS_COLOR } },
          axisLabel: {
            ...ECHART_AXIS_LABEL,
            formatter: shortNumber,
          },
          axisLine: {
            lineStyle: { color: ECHART_AXIS_COLOR, width: showGrid ? 1 : 0 },
          },
        },
        series: data.yyyAxis,
      }
      option.tooltip.trigger = 'axis'
      option.tooltip.formatter = (a) => {
        if (this._stack) {
          let clone = [...a]
          clone.reverse()
          a = clone
        }
        return ECHART_TOOLTIP_FORMATTER(a, dataFlags)
      }
      if (showLegend) {
        option.legend = ECHART_LEGEND()
        option.grid.top = 50
      }
      if (showMarkLine) option.grid.right = 60
      _applyChartColors(option, data._renderOption)
      // 加大左侧距离
      if (showHorizontal) option.grid.left = 100
      // 排他
      else if (showMutliYAxis && option.series.length > 1 && !this._stack) reOptionMutliYAxis(option)
      // v4.3 倾斜
      if (labelRotate) {
        option.xAxis.axisLabel.rotate = 45
        option.xAxis.axisLabel.interval = 0
        option.grid.containLabel = true // 保证标签完整显示
        option.grid.bottom = 0
      }

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(this._renderChartBarBefore(option, data), this), elid)
    })
  }

  _renderChartBarBefore(option) {
    return option
  }
}

// 排行榜
class ChartRank extends ChartBar {
  renderChart(data) {
    if (data.xAxis.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    super.renderChart({
      ...data,
      _renderOption: {
        ...(data._renderOption || {}),
        showHorizontal: true,
      },
    })

    $setTimeout(() => this._initRankScroll(), 200, `rank-scroll-${this.state.id || 'id'}`)
  }

  _initRankScroll() {
    const $body = $(this._$body)
    if ($body.find('.chart').length === 0) return
    $body.perfectScrollbar('destroy')
    $body.perfectScrollbar()
  }

  resize() {
    super.resize()
    $setTimeout(() => this._initRankScroll(), 400, `rank-scroll-${this.state.id || 'id'}`)
  }

  _renderChartBarBefore(option, data) {
    const numItems = (data.xAxis || []).length
    if (numItems === 0) return option

    const barH = 16
    const catGap = 8
    const bandH = barH + catGap * 2

    const gridTop = (option.grid && option.grid.top) || 30
    const gridBottom = (option.grid && option.grid.bottom) || 30

    // 按内容总高撑开图表
    const $chart = this._$body && this._$body.querySelector('.chart')
    if ($chart) {
      let chartH = $chart.clientHeight
      if (!chartH || chartH < 60) chartH = 320
      $chart.style.height = Math.max(numItems * bandH + gridTop + gridBottom, chartH) + 'px'
    }

    option.grid.height = numItems * bandH
    option.grid.containLabel = true
    option.grid.left = 0
    option.yAxis.inverse = true

    const radius = [0, 6, 6, 0]
    const rankColors = ['#F5A623', '#9E9E9E', '#CD7F32']
    const baseColor = (option.color && option.color[0]) || RBCOLORS[0]

    option.series.forEach((s) => {
      s.barWidth = barH
      s.barCategoryGap = catGap
      s.itemStyle = {
        ...(s.itemStyle || {}),
        borderRadius: radius,
        color: (p) => (p.dataIndex < 3 ? rankColors[p.dataIndex] : baseColor),
      }
      s.showBackground = true
      s.backgroundStyle = { color: '#f0f0f0', borderRadius: radius }
    })

    const _axisLabel = option.yAxis.axisLabel || {}
    option.yAxis.axisLabel = {
      ..._axisLabel,
      formatter: (val, idx) => (idx < 3 ? `{r${idx}|${idx + 1}. ${val}}` : `${idx + 1}. ${val}`),
      rich: {
        r0: { color: rankColors[0], fontWeight: 'bold' },
        r1: { color: rankColors[1], fontWeight: 'bold' },
        r2: { color: rankColors[2], fontWeight: 'bold' },
      },
    }

    return option
  }
}

// 堆叠柱状图
class ChartBar2 extends ChartBar {
  constructor(props) {
    super(props)
    this._stack = true
  }
}

// 折线柱状图
class ChartBar3 extends ChartBar {
  constructor(props) {
    super(props)
    this._overLine = true
  }
}

// 柏拉图/帕累托图
class ChartPareto extends ChartBar3 {
  constructor(props) {
    super(props)
  }

  _renderChartBarBefore(option, data) {
    const dataFlags = data._renderOption.dataFlags || []
    let sums = 0
    data.yyyAxis[0].data.forEach((v) => {
      sums += parseFloat(v)
    })

    option.tooltip.formatter = (a) => {
      let aa = [a[0], { ...a[0], seriesName: '本项占比', seriesIndex: 1, value: ((a[0].value * 100) / sums).toFixed(2) }, { ...a[1], seriesIndex: 2 }]
      let dataFlags2 = [dataFlags[0], dataFlags[1], dataFlags[1]]
      return ECHART_TOOLTIP_FORMATTER(aa, dataFlags2)
    }
    return option
  }
}

// 饼图
class ChartPie extends BaseChart {
  renderChart(data) {
    if (data.data.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-pie-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart pie" id={elid} /> }, () => {
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const showLegend = data._renderOption && data._renderOption.showLegend
      const dataFlags = data._renderOption.dataFlags || []

      data = { ...data, type: 'pie', radius: '71%', cursor: 'default' }
      if (showNumerical) {
        data.label = {
          formatter: function (a) {
            return `${a.data.name} (${formatThousands(a.data.value, dataFlags[0])})`
          },
        }
      }
      const option = {
        ...$clone(ECHART_BASE),
        series: [data],
      }
      option.tooltip.trigger = 'item'
      option.tooltip.formatter = function (a) {
        return `<b>${a.data.name}</b> <br/> ${a.marker} ${a.seriesName} : ${formatThousands(a.data.value, dataFlags[0])} (${a.percent}%)`
      }
      if (showLegend) option.legend = ECHART_LEGEND(true)
      _applyChartColors(option, data._renderOption)

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(option, this), elid)
    })
  }
}

// 漏斗图
class ChartFunnel extends BaseChart {
  renderChart(data) {
    if (data.data.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-funnel-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart funnel" id={elid} /> }, () => {
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const showLegend = data._renderOption && data._renderOption.showLegend
      const dataFlags = data._renderOption.dataFlags || []

      const option = {
        ...$clone(ECHART_BASE),
        series: [
          {
            type: 'funnel',
            sort: 'none',
            gap: 1,
            top: 30,
            bottom: 20,
            data: data.data,
            cursor: 'default',
            label: {
              show: true,
              position: 'inside',
              formatter: function (a) {
                let text = a.data.name
                if (showNumerical) text += ` (${formatThousands(a.data.value, dataFlags[a.dataIndex])})`
                if (a.data.cvr) text += `\n${$L('转化率')} ${a.data.cvr}%`
                return text
              },
              lineHeight: 16,
            },
          },
        ],
      }
      // option.grid.right = 60
      option.tooltip.trigger = 'item'
      option.tooltip.formatter = function (a) {
        if (data.xLabel) return `<b>${a.name}</b> <br/> ${a.marker} ${data.xLabel} : ${formatThousands(a.value, dataFlags[a.dataIndex])}`
        else return `<b>${a.name}</b> <br/> ${a.marker} ${formatThousands(a.value, dataFlags[a.dataIndex])}`
      }
      if (showLegend) option.legend = ECHART_LEGEND(true)
      _applyChartColors(option, data._renderOption)

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(option, this), elid)
    })
  }
}

// 树图
const LEVELS_SPLIT = '--------'
class ChartTreemap extends BaseChart {
  renderChart(data) {
    if (data.data.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-treemap-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart treemap" id={elid} /> }, () => {
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const dataFlags = data._renderOption.dataFlags || []

      const option = {
        ...$clone(ECHART_BASE),
        series: [
          {
            data: data.data,
            type: 'treemap', // sunburst
            width: '100%',
            height: '100%',
            top: window.render_preview_chart ? 0 : 15, // In preview
            breadcrumb: { show: false },
            roam: false, // Disabled drag and mouse wheel
            levels: [
              {
                itemStyle: {
                  gapWidth: 1,
                },
              },
              {
                itemStyle: {
                  gapWidth: 0,
                },
              },
              {
                itemStyle: {
                  gapWidth: 0,
                },
              },
            ],
          },
        ],
      }
      option.tooltip.trigger = 'item'
      option.tooltip.formatter = function (a) {
        const p = a.value > 0 ? ((a.value * 100) / data.xAmount).toFixed(2) : 0
        return `<b>${a.name.split(LEVELS_SPLIT).join('<br/>')}</b> <br/> ${a.marker} ${data.xLabel} : ${formatThousands(a.value, dataFlags[0])} (${p}%)`
      }
      option.label = {
        formatter: function (a) {
          const ns = a.name.split(LEVELS_SPLIT)
          return ns[ns.length - 1] + (showNumerical ? ` (${formatThousands(a.value, dataFlags[0])})` : '')
        },
      }
      _applyChartColors(option, data._renderOption)

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(option, this), elid)
    })
  }
}

// 词云
class ChartDolor extends BaseChart {
  renderChart(data) {
    // 过滤 0 计数
    const filtered = data.data.filter((item) => (parseFloat(item.value) || 0) > 0)
    if (filtered.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const showNumerical = data._renderOption && data._renderOption.showNumerical
    const themeStyle = data._renderOption ? data._renderOption.themeStyle : null
    const colors = themeStyle && COLOR_PALETTES[themeStyle] ? COLOR_PALETTES[themeStyle] : RBCOLORS

    let maxVal = 0
    let minVal = Infinity
    filtered.forEach((item) => {
      const v = parseFloat(item.value) || 0
      if (v > maxVal) maxVal = v
      if (v < minVal) minVal = v
    })
    if (minVal === Infinity) minVal = 0

    const MIN_FONT = 14
    const MAX_FONT = 52

    const sorted = [...filtered].sort((a, b) => (parseFloat(b.value) || 0) - (parseFloat(a.value) || 0))

    const words = sorted.map((item, idx) => {
      const v = parseFloat(item.value) || 0
      let fontSize, fontWeight
      if (maxVal === minVal) {
        fontSize = (MIN_FONT + MAX_FONT) / 2
        fontWeight = 500
      } else {
        const ratio = (v - minVal) / (maxVal - minVal)
        fontSize = MIN_FONT + ratio * (MAX_FONT - MIN_FONT)
        fontWeight = Math.round(300 + ratio * 600) // 300-900
      }
      const color = colors[idx % colors.length]

      return (
        <span
          key={`dolor-${idx}`}
          className="dolor-word"
          title={`${item.name} : ${formatThousands(v)}`}
          style={{
            fontSize: `${Math.round(fontSize)}px`,
            fontWeight: fontWeight,
            color: color,
          }}>
          {item.name}
          {showNumerical && <span className="dolor-count">({formatThousands(v)})</span>}
        </span>
      )
    })

    const chartdata = (
      <div className="chart dolor" ref={(c) => (this._$chart = c)}>
        <div className="dolor-inner">{words}</div>
      </div>
    )
    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      this.resize()
    })
  }

  _layoutSpiral() {
    const $chart = $(this._$chart)
    if (!$chart || !$chart.length) return
    const $inner = $chart.find('.dolor-inner')
    const zoom = this._dolorZoom || 1
    const pw = $chart.width()
    const ph = $chart.height()
    if (pw < 50 || ph < 50) {
      $setTimeout(() => this._layoutSpiral(), 200, `dolor-layout-${this.state.id}`)
      return
    }
    const cw = pw / zoom
    const ch = ph / zoom
    const cx = cw / 2
    const cy = ch / 2
    const placed = []
    const $words = $inner.find('.dolor-word')

    let totalH = 0
    $words.each((idx, el) => {
      totalH += $(el).outerHeight()
    })
    const avgH = $words.length > 0 ? totalH / $words.length : 20
    const spiralA = Math.max(avgH * 0.8, 8) // r = a * theta
    const dtheta = 0.1

    $words.each((idx, el) => {
      const $w = $(el)
      const w = $w.outerWidth()
      const h = $w.outerHeight()
      const gap = 4

      let theta = 0
      let x = cx - w / 2
      let y = cy - h / 2
      let found = false

      for (let i = 0; i < 5000 && !found; i++) {
        const r = spiralA * theta
        x = cx + r * Math.cos(theta) - w / 2
        y = cy + r * Math.sin(theta) - h / 2

        if (x >= 2 && y >= 2 && x + w <= cw - 2 && y + h <= ch - 2) {
          let hit = false
          for (let j = 0; j < placed.length; j++) {
            const p = placed[j]
            if (x < p.x + p.w + gap && x + w + gap > p.x && y < p.y + p.h + gap && y + h + gap > p.y) {
              hit = true
              break
            }
          }
          if (!hit) found = true
        }

        if (!found) theta += dtheta
      }

      placed.push({ x, y, w, h })
      $w.css({
        position: 'absolute',
        left: `${Math.round(x)}px`,
        top: `${Math.round(y)}px`,
      })
    })
  }

  resize() {
    $setTimeout(
      () => {
        if (!this._$chart) return

        const ch = $(this._$chart).height()
        const zoom = ch > 330 ? 1.5 : ch > 200 ? 1.2 : 1
        this._dolorZoom = zoom
        $(this._$chart).find('.dolor-inner').css('zoom', zoom)
        this._layoutSpiral()
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }
}

// ~ 审批列表
const APPROVAL_STATES = {
  1: ['warning', $L('待审批')],
  10: ['success', $L('通过')],
  11: ['danger', $L('驳回')],
}
class ApprovalList extends BaseChart {
  constructor(props) {
    super(props)
    this.__approvalForms = {}
  }

  renderChart(data, viewState) {
    viewState = viewState || 1

    let stats = []
    let statsTotal = 0
    Object.keys(APPROVAL_STATES).forEach((state) => {
      let len = (data['state' + state] || []).length
      stats.push([~~state, len])
      statsTotal += len
    })

    if (statsTotal === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const statsComp = (
      <div className="progress-wrap sticky">
        <div className="progress">
          {stats.map((item) => {
            const s = APPROVAL_STATES[item[0]]
            if (!s || s[1] <= 0) return null

            const p = ((item[1] * 100) / statsTotal).toFixed(1) + '%'
            return (
              <div
                key={s[0]}
                className={`progress-bar bg-${s[0]} ${viewState === item[0] && 'active'}`}
                style={{ width: p }}
                onClick={() => {
                  this.renderChart(data, item[0])
                }}>
                {s[1]} ({item[1]}
                {item[1] >= 500 ? '+' : ''})
              </div>
            )
          })}
        </div>
      </div>
    )

    const viewData = data['state' + viewState] || []
    const tableComp =
      viewData.length === 0 ? (
        <div className="chart-undata must-center">
          <i className="zmdi zmdi-check icon text-success" /> {$L('你已完成所有审批')}
        </div>
      ) : (
        <div>
          <table className="table table-striped table-hover">
            <thead>
              <tr>
                <th style={{ minWidth: 140 }}>{$L('提交人')}</th>
                <th style={{ minWidth: 140 }}>{$L('审批记录')}</th>
                <th width="90" />
              </tr>
            </thead>
            <tbody>
              {viewData.map((item, idx) => {
                return (
                  <tr key={`approval-${idx}`}>
                    <td className="user-avatar cell-detail user-info">
                      <img src={`${rb.baseUrl}/account/user-avatar/${item[0]}`} alt="Avatar" />
                      <span>{item[1]}</span>
                      <span className="cell-detail-description">
                        <div className="float-left">
                          <DateShow date={item[2]} />
                        </div>
                        {item[8] > 0 && <span className="float-left text-danger ml-1">({$L('已超时 %s', $sec2Time(item[8]))})</span>}
                        {item[8] < 0 && <span className="float-left text-warning ml-1">({$L('%s 后超时', $sec2Time(Math.abs(item[8])))})</span>}
                      </span>
                    </td>
                    <td className="cell-detail">
                      <a
                        href="#!/View/"
                        title={$L('查看记录')}
                        onClick={(e) => {
                          this._listenerStateChanged42(e)
                          $openView(item[3], e)
                        }}>
                        {item[4]}
                      </a>
                      <span className="cell-detail-description">{item[6]}</span>
                    </td>
                    <td className="actions text-right text-nowrap">
                      {viewState === 1 && (
                        <button type="button" className="btn btn-secondary btn-sm" onClick={() => this.approve(item[3], item[5], item[7])}>
                          {$L('审批')}
                        </button>
                      )}
                      {viewState === 10 && <span className="text-success">{$L('通过')}</span>}
                      {viewState === 11 && <span className="text-danger">{$L('驳回')}</span>}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
          {viewData.length >= 500 && (
            <div className="m-2 text-center text-warning">
              <i className="mdi mdi-information-outline" /> {$L('最多显示最近 500 条')}
            </div>
          )}
        </div>
      )

    const chartdata = (
      <div className="chart ApprovalList">
        {statsComp}
        {tableComp}
      </div>
    )
    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      const $tb = $(this._$body)
      $tb &&
        $tb
          .find('.ApprovalList')
          .css('height', $tb.height() - 5)
          .perfectScrollbar()
    })
  }

  resize() {
    $setTimeout(
      () => {
        const $tb = $(this._$body)
        $tb && $tb.find('.ApprovalList').css('height', $tb.height() - 5)
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }

  approve(record, approval, entity) {
    window.event && window.event.preventDefault()
    if (this.__approvalForms[record]) {
      this.__approvalForms[record].show()
    } else {
      const that = this
      renderRbcomp(
        // eslint-disable-next-line react/jsx-no-undef
        <ApprovalApproveForm
          id={record}
          approval={approval}
          entity={entity}
          call={() => {
            if (that.__approvalForms[record]) that.__approvalForms[record].hide(true)
            that.loadChartData()
          }}
        />,
        function () {
          that.__approvalForms[record] = this
        },
      )
    }
  }

  // 打开记录后操作审批，这里自动刷新
  _listenerStateChanged42() {
    $(document)
      .off('visibilitychange._listenerStateChanged42')
      .on('visibilitychange._listenerStateChanged42', () => {
        if (document.visibilityState === 'visible') {
          if ($storage.get('_listenerStateChanged42')) {
            $storage.remove('_listenerStateChanged42')
            $(document).off('visibilitychange._listenerStateChanged42')
            this.loadChartData()
          }
        }
      })
  }
}

// ~ 我的日程
class FeedsSchedule extends BaseChart {
  renderChart(data) {
    const table =
      (data || []).length === 0 ? (
        <div className="chart-undata must-center" style={{ marginTop: -15 }}>
          <i className="zmdi zmdi-check icon text-success" /> {$L('暂无待办日程')}
          <br />
          {$L('过期超过 30 天的日程将不再显示')}
        </div>
      ) : (
        <div>
          <table className="table table-striped table-hover">
            <thead>
              <tr>
                <th style={{ minWidth: 140 }}>{$L('日程内容')}</th>
                <th style={{ minWidth: 140 }}>{$L('日程时间')}</th>
                <th width="90" />
              </tr>
            </thead>
            <tbody>
              {data.map((item, idx) => {
                // 过期
                let scheduleTimeTip
                if ($expired(item.scheduleTime)) {
                  scheduleTimeTip = <span className="badge badge-danger">{$L('已过期')}</span>
                } else if ($expired(item.scheduleTime, -60 * 60 * 24 * 3)) {
                  scheduleTimeTip = <span className="badge badge-warning">{$fromNow(item.scheduleTime)}</span>
                } else {
                  scheduleTimeTip = <span className="badge badge-info">{$fromNow(item.scheduleTime)}</span>
                }

                return (
                  <tr key={`schedule-${idx}`}>
                    <td className="cell-detail">
                      <a href={`${rb.baseUrl}/app/redirect?id=${item.id}`} className="content text-break" dangerouslySetInnerHTML={{ __html: item.content }} />
                      {item.relatedRecord && (
                        <span className="cell-detail-description fs-12">
                          {item.relatedRecord.entityLabel || $L('关联记录')} :&nbsp;
                          <a href="#!/View/" onClick={(e) => $openView(item.relatedRecord.id, e)} title={$L('查看记录')}>
                            {item.relatedRecord.text}
                          </a>
                        </span>
                      )}
                    </td>
                    <td className="cell-detail">
                      <div>{item.scheduleTime.substr(0, 16)}</div>
                      <span className="cell-detail-description">{scheduleTimeTip}</span>
                    </td>
                    <td className="actions text-right text-nowrap">
                      <button type="button" className="btn btn-secondary btn-sm" onClick={() => this.handleFinish(item.id)}>
                        {$L('完成')}
                      </button>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )

    const chartdata = <div className="chart FeedsSchedule">{table}</div>
    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      const $tb = $(this._$body)
      $tb
        .find('.FeedsSchedule')
        .css('height', $tb.height() - 13)
        .perfectScrollbar()
      $tb.find('.content').each(function () {
        $(this).attr('title', $(this).text())
      })
      this._$tb = $tb
    })
    return table
  }

  resize() {
    $setTimeout(
      () => {
        if (this._$tb) this._$tb.find('.FeedsSchedule').css('height', this._$tb.height() - 13)
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }

  handleFinish(id) {
    const that = this
    RbAlert.create($L('确认完成此日程？'), {
      confirm: function () {
        this.disabled(true)
        $.post(`/feeds/post/finish-schedule?id=${id}`, (res) => {
          if (res.error_code === 0) {
            this.hide()
            RbHighbar.success($L('日程已完成'))
            that.loadChartData()
          } else {
            RbHighbar.error(res.error_msg)
            this.disabled()
          }
        })
      },
    })
  }
}

// 雷达图
class ChartRadar extends BaseChart {
  renderChart(data) {
    if (data.indicator.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-radar-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart radar" id={elid} /> }, () => {
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const showLegend = data._renderOption && data._renderOption.showLegend
      const dataFlags = data._renderOption.dataFlags || []

      const option = {
        ...$clone(ECHART_BASE),
        radar: {
          indicator: data.indicator,
          name: {
            textStyle: {
              color: '#555',
              fontSize: 12,
            },
          },
          splitNumber: 4,
          splitArea: {
            areaStyle: {
              // color: ['#fff', '#fff', '#fff', '#fff', '#fff'],
            },
          },
          splitLine: {
            lineStyle: {
              color: ECHART_AXIS_COLOR,
            },
          },
          axisLine: {
            lineStyle: {
              color: ECHART_AXIS_COLOR,
            },
          },
        },
        series: [
          {
            type: 'radar',
            symbol: 'circle',
            symbolSize: 6,
            label: {
              show: showNumerical,
              formatter: function (a) {
                return formatThousands(a.value, dataFlags[a.dataIndex])
              },
            },
            lineStyle: {
              normal: { width: 2 },
              emphasis: { width: 3 },
              cursor: 'default',
            },
            data: data.series,
          },
        ],
      }
      option.grid.left = 30
      option.tooltip.trigger = 'item'
      option.tooltip.formatter = function (a) {
        const tooltip = [`<b>${a.name}</b>`]
        a.value.forEach((item, idx) => {
          tooltip.push(`${data.indicator[idx].name} : ${formatThousands(item, dataFlags[a.dataIndex])}`)
        })
        return tooltip.join('<br/>')
      }
      if (showLegend) option.legend = ECHART_LEGEND(true)
      _applyChartColors(option, data._renderOption)

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(option, this), elid)
    })
  }
}

// 散点图
class ChartScatter extends BaseChart {
  renderChart(data) {
    if (data.series.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-scatter-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart scatter" id={elid} /> }, () => {
      const showGrid = data._renderOption && data._renderOption.showGrid
      const showNumerical = data._renderOption && data._renderOption.showNumerical
      const showLegend = data._renderOption && data._renderOption.showLegend
      const dataFlags = data._renderOption.dataFlags || []
      const showMarkLine = data._renderOption ? data._renderOption.showMarkLine : null

      const axisOption = {
        splitLine: {
          lineStyle: { color: ECHART_AXIS_COLOR, width: showGrid ? 1 : 0, type: 'solid' },
        },
        axisLabel: {
          ...ECHART_AXIS_LABEL,
          formatter: shortNumber,
        },
        axisLine: {
          lineStyle: { color: ECHART_AXIS_COLOR },
        },
        scale: false,
      }

      const seriesData = []
      data.series.forEach((item) => {
        seriesData.push({
          ...item,
          type: 'scatter',
          symbolSize: function (data) {
            const s = Math.sqrt(~~data[0])
            return Math.max(Math.min(s, 120), 8)
          },
          cursor: 'default',
          label: {
            show: showNumerical,
            position: 'top',
            formatter: function (a) {
              return a.data.length === 3 ? a.data[2] : `(${a.data[0]}) (${a.data[1]})`
            },
          },
        })
      })

      // v4.4-b4
      if (showMarkLine) {
        const avgValues = data._renderOption.avgValues || []
        seriesData.forEach((item, idx) => {
          let markLine = ECHART_MARK_LINE2(showNumerical, dataFlags[idx])
          const avg = avgValues[idx]
          const dataLine = []
          if (Array.isArray(avg)) {
            if (avg[0] !== null && avg[0] !== undefined) dataLine.push({ xAxis: avg[0], name: $L('均线') })
            else dataLine.push({ type: 'average', name: $L('均线'), valueIndex: 0 })
            if (avg[1] !== null && avg[1] !== undefined) dataLine.push({ yAxis: avg[1], name: $L('均线') })
            else dataLine.push({ type: 'average', name: $L('均线'), valueIndex: 1 })
          }
          if (dataLine.length > 0) {
            markLine.data = dataLine
          } else {
            markLine.data = [
              { type: 'average', name: $L('均线'), valueIndex: 0 },
              { type: 'average', name: $L('均线'), valueIndex: 1 },
            ]
          }
          item.markLine = markLine
        })
      }

      const option = {
        ...$clone(ECHART_BASE),
        xAxis: { ...axisOption },
        yAxis: { ...axisOption },
        series: seriesData,
      }
      option.tooltip.trigger = 'item'
      option.tooltip.formatter = function (a) {
        const tooltip = []
        if (a.value.length === 3) {
          tooltip.push(`<b>${a.value[2]}</b>`)
        }
        tooltip.push(`${data.dataLabel[0]} : ${formatThousands(a.value[0], dataFlags[0])}`)
        tooltip.push(`${data.dataLabel[1]} : ${formatThousands(a.value[1], dataFlags[1])}`)
        return tooltip.join('<br>')
      }
      if (showLegend) {
        option.legend = ECHART_LEGEND()
        option.grid.top = 50
      }
      _applyChartColors(option, data._renderOption)

      option.__id = this.props.id
      this._echarts = renderEChart(_ChartWrapper43(option, this), elid)
    })
  }
}

// ~ 我的任务
class ProjectTasks extends BaseChart {
  renderChart(data) {
    const table =
      (data || []).length === 0 ? (
        <div className="chart-undata must-center">
          <i className="zmdi zmdi-check icon text-success" /> {$L('你已完成所有任务')}
        </div>
      ) : (
        <div>
          <table className="table table-striped table-hover">
            <thead>
              <tr>
                <th width="44" />
                <th>{$L('任务')}</th>
                <th style={{ minWidth: 150 }}>{$L('时间')}</th>
              </tr>
            </thead>
            <tbody>
              {data.map((item) => {
                let deadlineClass
                if (item.deadline && !item.endTime) {
                  if ($expired(item.deadline)) {
                    deadlineClass = 'badge-danger'
                  } else if ($expired(item.deadline, -60 * 60 * 24 * 3)) {
                    deadlineClass = 'badge-warning'
                  } else {
                    deadlineClass = 'badge-info'
                  }
                }

                return (
                  <tr key={item.id} className={`status-${item.status} priority-${item.priority}`}>
                    <td className="align-text-top pr-0">
                      <label className="custom-control custom-control-sm custom-checkbox custom-control-inline ptask" title={$L('完成')}>
                        <input className="custom-control-input" type="checkbox" disabled={item.planFlow === 2} onClick={(e) => this._toggleStatus(item, e)} />
                        <span className="custom-control-label" />
                      </label>
                    </td>
                    <td className="cell-detail">
                      <a title={item.taskName} href={`${rb.baseUrl}/app/redirect?id=${item.id}`} className="content">
                        <p className="text-break">
                          [{item.taskNumber}] {item.taskName}
                        </p>
                      </a>
                      <span className="cell-detail-description">{item.projectName}</span>
                    </td>
                    <td className="text-muted align-text-top">
                      <div>
                        <span className="mr-1">{$L('创建时间')}</span>
                        <DateShow date={item.createdOn} />
                      </div>
                      {item.endTime && (
                        <div>
                          <span className="mr-1">{$L('完成时间')}</span>
                          <DateShow date={item.endTime} />
                        </div>
                      )}
                      {deadlineClass && (
                        <span className={`badge ${deadlineClass}`} title={item.deadline}>
                          {$L('到期时间')} {$fromNow(item.deadline)}
                        </span>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )

    const chartdata = <div className="chart ProjectTasks">{table}</div>
    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      const $tb = $(this._$body)
      $tb
        .find('.ProjectTasks')
        .css('height', $tb.height() - 13)
        .perfectScrollbar()
      this._$tb = $tb
    })
    return table
  }

  resize() {
    $setTimeout(
      () => {
        if (this._$tb) this._$tb.find('.ProjectTasks').css('height', this._$tb.height() - 13)
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }

  _toggleStatus(item, e) {
    const $target = $(e.currentTarget)
    const data = {
      status: $target.prop('checked') ? 1 : 0,
      metadata: { id: item.id },
    }

    $.post('/app/entity/common-save', JSON.stringify(data), (res) => {
      if (res.error_code > 0) return RbHighbar.error(res.error_msg)
      $target.parents('tr').removeClass('status-0 status-1').addClass(`status-${data.status}`)
    })
  }
}

// ~~ 数据列表
class DataList extends BaseChart {
  componentDidMount() {
    super.componentDidMount()

    if (this.props.type === 'DataList') {
      const $op = $(this._$box).find('.chart-oper')
      $op.find('.J_chart-edit').on('click', (e) => {
        $stopEvent(e, true)
        RbHighbar.create('[DEPRECATED] 该功能将在下一版本禁用')
      })
    }
  }

  renderChart(data) {
    if (data.error === 'UNSET') {
      super.renderError(
        <RF>
          <span>{$L('当前图表无数据')}</span>
          {this.props.isManageable && rb.currentUser && <div>{WrapHtml($L('请先 [编辑图表](###)'))}</div>}
        </RF>,
        () => {
          $(this._$body)
            .find('a')
            .on('click', (e) => {
              $stopEvent(e, true)
              $(this._$box).find('.chart-oper .J_chart-edit').trigger('click')
            })
        },
      )
      return
    }

    const extconfig2 = this.state.config.extconfig
    const listFields = data.fields
    const listData = data.data
    const lastIndex = listFields.length

    const table =
      listData.length === 0 ? (
        <div className="chart-undata must-center">{$L('暂无数据')}</div>
      ) : (
        <table className="table table-hover table-bordered table-striped table-sortable">
          <thead>
            <tr ref={(c) => (this._$head = c)}>
              {listFields.map((item) => {
                let sortClazz = null
                if (extconfig2 && extconfig2.sort) {
                  const s = extconfig2.sort.split(':')
                  if (s[0] === item.field && s[1] === 'asc') sortClazz = 'sort-asc'
                  if (s[0] === item.field && s[1] === 'desc') sortClazz = 'sort-desc'
                }

                return (
                  <th
                    key={item.field}
                    data-field={item.field}
                    className={sortClazz}
                    onClick={(e) => {
                      if (window.UNSORT_FIELDTYPES.includes(item.type)) return

                      const $th = $(e.currentTarget)
                      const hasAsc = $th.hasClass('sort-asc'),
                        hasDesc = $th.hasClass('sort-desc')

                      $(this._$head).find('th').removeClass('sort-asc sort-desc')
                      if (hasDesc) $th.addClass('sort-asc')
                      else if (hasAsc) $th.addClass('sort-desc')
                      else $th.addClass('sort-asc')

                      // refresh
                      const config2 = this.state.config
                      if (!config2.extconfig) config2.extconfig = {}
                      config2.extconfig.sort = `${item.field}:${$th.hasClass('sort-desc') ? 'desc' : 'asc'}`
                      this.setState({ config: config2 }, () => this.loadChartData(true))
                    }}>
                    <div>{item.label}</div>
                  </th>
                )
              })}
              <th width="40" className="no-sort" />
            </tr>
          </thead>
          <tbody>
            {listData.map((row) => {
              const lastCell = row[lastIndex]
              return (
                <tr key={`tr-${lastCell.id}`} data-id={lastCell.id} onDoubleClick={() => $openView(lastCell.id)}>
                  {row.map((c, idx) => {
                    if (idx === lastIndex) return null // Last is ID

                    if (data.nameField && data.nameField === listFields[idx].field) {
                      return this.renderCell(row[lastIndex], listFields[idx], '$NAME$')
                    } else {
                      return this.renderCell(c, listFields[idx])
                    }
                  })}
                  <td className="open-newtab">
                    <a href="#!/View/" onClick={(e) => $openView(lastCell.id, e)} title={$L('查看记录')}>
                      <i className="zmdi zmdi-open-in-new icon" />
                    </a>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      )

    const chartdata = <div className="chart ctable table-header-fixed2">{table}</div>
    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      this._$tb = $(this._$body)
      this._$tb
        .find('.ctable')
        .css('height', this._$tb.height() - 20)
        .perfectScrollbar()

      const $trs = this._$tb.find('tbody tr').on('mousedown', function () {
        $trs.removeClass('highlight')
        $(this).addClass('highlight')
      })
    })
  }

  renderCell(cellVal, field, renderType) {
    return CellRenders.render(cellVal, renderType || field.type, 'auto', `cell-${field.field}`)
  }

  resize() {
    $setTimeout(
      () => {
        if (this._$tb) this._$tb.find('.ctable').css('height', this._$tb.height() - 20)
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }

  export() {
    const table = $(this._$body).find('table.table')[0]
    if (table) {
      this.exportTable(table)
    } else {
      RbHighbar.createl('暂无数据')
    }
  }
}

// 地图（点）
class ChartCNMap extends BaseChart {
  renderChart(data) {
    this.__dataLast = data
    if (data.data.length === 0) {
      this.renderError($L('暂无数据'))
      return
    }

    const elid = `echarts-cnmap-${this.state.id || 'id'}`
    this.setState({ chartdata: <div className="chart cnmap" id={elid} /> }, () => {
      const _renderOption = data._renderOption || {}
      const themeStyle = data._renderOption.themeStyle
      const defaultZoom = _renderOption.defaultZoom || 10

      // #1 Map
      $useMap(() => {
        this._componentWillUnmount()

        const _BMapGL = window.BMapGL
        this._map = new _BMapGL.Map(elid, {})
        if (themeStyle) {
          // dark light
          this._map.setMapStyleV2({
            styleJson: themeStyle === 'dark' ? window.MAP_STYLE_DARK : window.MAP_STYLE_LIGHT,
          })
        }
        // 中心点
        let point = new _BMapGL.Point(116.414, 39.915)
        if (data.data[0] && data.data[0][1]) {
          const first = data.data[0][1].split(',')
          point = new _BMapGL.Point(first[0], first[1])
        }
        this._map.centerAndZoom(point, defaultZoom)
        this._map.enableScrollWheelZoom(true)
        // 刻度
        const scaleCtrl = new _BMapGL.ScaleControl()
        this._map.addControl(scaleCtrl)
        // 类型
        // const typeCtrl = new _BMapGL.MapTypeControl()
        // this._map.addControl(typeCtrl)
        // 定位
        const locCtrl = new _BMapGL.LocationControl()
        this._map.addControl(locCtrl)

        // #2 Cluster
        // https://lbs.baidu.com/index.php?title=jspopularGL/guide/cluster#service-page-anchor1
        $useScript('/assets/lib/charts/bmap-cluster.js?v=0.0.10', () => {
          this._renderCluster(data, this._map)
        })
      }, false)
    })
  }

  _renderCluster(data, map) {
    const _BMapGL = window.BMapGL
    const _Cluster = window.Cluster
    const points = _Cluster.pointTransformer(data.data, function (data) {
      return {
        point: (data[1] || '0,0').split(','),
        properties: {
          name: data[0] || '-',
          data: data,
        },
      }
    })

    this._cluster = new _Cluster.View(map)
    this._cluster.on(_Cluster.ClusterEvent.CLICK, (e) => {
      console.log('CLICK', e)
    })
    this._cluster.on(_Cluster.ClusterEvent.MOUSE_OVER, (e) => {
      console.log('MOUSE_OVER', e)
      if (e && e.properties) {
        let content = `<div class="CNMAP-tip"><strong>${e.properties.name}</strong>`
        data.name.forEach((item, idx) => {
          if (idx > 0) {
            content += `<div>${item} : ${e.properties.data[idx + 1]}</div>`
          }
        })
        content += '</div>'

        const iw = new _BMapGL.InfoWindow(content, {
          width: 249,
          title: false,
          // enableAutoPan: false,
        })
        map.openInfoWindow(iw, new _BMapGL.Point(e.latLng[0], e.latLng[1]))
      }
    })
    this._cluster.on(_Cluster.ClusterEvent.MOUSE_OUT, (e) => {
      console.log('MOUSE_OUT', e)
      map.closeInfoWindow()
    })
    this._cluster.setData(points)
  }

  _componentWillUnmount() {
    if (this._map) {
      this._map.clearOverlays()
      this._map = null
    }
    this._cluster && this._cluster.destroy()
  }

  componentWillUnmount() {
    this._componentWillUnmount()
  }

  export() {
    RbHighbar.createl('该图表暂不支持导出')
  }
}

class HeadingText extends BaseChart {
  constructor(props) {
    super(props)
    this.state.title = null
  }

  renderChart() {
    const config2 = this.state.config.extconfig || {}
    let style2 = { ...config2.style }
    if (style2.fontSize) style2.fontSize = ~~style2.fontSize
    // bg
    style2.bgcolor = style2.bgcolor || 'transparent'
    $(this._$box).parent().css({ backgroundColor: style2.bgcolor })
    delete style2.bgcolor

    const H = (
      <div className="must-center">
        <h1 className="m-0 text-ellipsis" style={style2}>
          {this._flashContent(config2.title)}
        </h1>
      </div>
    )
    this.setState({ chartdata: H }, () => {
      if (this.__timer) {
        clearInterval(this.__timer)
        this.__timer = null
      }

      if (config2.title && config2.title.includes('{NOW}')) {
        this.__timer = setInterval(() => {
          $(this._$box).find('h1').text(this._flashContent(config2.title))
        }, 1000)
      }

      // v42 radius
      if ((config2.style || {}).bgradius) {
        $(this._$box).parents('.chart-box').css('border-radius', ~~config2.style.bgradius)
        $(this._$box).parents('.grid-stack-item-content').css('border-radius', ~~config2.style.bgradius)
      }
    })
  }

  _flashContent(text) {
    if (text) {
      if (text.includes('{NOW}')) text = text.replace('{NOW}', moment().format('YYYY-MM-DD HH:mm:ss'))
      if (text.includes('{USER}')) text = text.replace('{USER}', $('.rb-user-nav .user-name:eq(0)').text())
      return text
    }
    return $L('标题文字')
  }

  componentDidMount() {
    super.componentDidMount()

    // class
    $(this._$box).parent().parent().addClass('HeadingText')

    // action
    const $op = $(this._$box).find('.chart-oper')
    $op.find('.J_fullscreen, .J_source').remove()
    $op.find('.J_chart-edit').on('click', (e) => {
      $stopEvent(e, true)

      let config2 = this.state.config.extconfig || {}
      renderRbcomp(
        // eslint-disable-next-line react/jsx-no-undef
        <HeadingTextSettings
          chart={this.props.id}
          {...config2}
          onConfirm={(s) => {
            const c = { ...this.state.config }
            c.extconfig = { ...config2, ...s }
            if (typeof window.save_dashboard === 'function') {
              this.setState({ config: c }, () => this.loadChartData())
            } else {
              console.log('No `save_dashboard` found :', s)
            }
          }}
        />,
      )
    })
  }
}

class EmbedFrame extends BaseChart {
  renderChart(data) {
    const config2 = this.state.config.extconfig || {}
    if (!config2.url) {
      super.renderError(
        <RF>
          <span>{$L('当前图表无数据')}</span>
          {this.props.isManageable && rb.currentUser && <div>{WrapHtml($L('请先 [编辑图表](###)'))}</div>}
        </RF>,
        () => {
          $(this._$box)
            .find('.chart-undata a')
            .on('click', (e) => {
              $stopEvent(e, true)
              $(this._$box).find('.chart-oper .J_chart-edit').trigger('click')
            })
        },
      )
      return
    }

    const url = data.url || config2.url
    const F = (
      <div className="iframe">
        <iframe src={url} frameBorder="0" width="100%" height="100%" sandbox="allow-scripts allow-same-origin allow-forms allow-popups" />
      </div>
    )
    config2.title = config2.title || this.state.title || $L('嵌入页面')
    this.setState({ chartdata: F, title: config2.title }, () => {})
  }

  componentDidMount() {
    super.componentDidMount()

    let config2 = this.state.config.extconfig || {}
    // action
    const $op = $(this._$box).find('.chart-oper')
    $op.find('.J_source').attr('href', config2.url || 'about:blank')
    $op.find('.J_chart-edit').on('click', (e) => {
      $stopEvent(e, true)

      config2 = this.state.config.extconfig || {}
      renderRbcomp(
        // eslint-disable-next-line react/jsx-no-undef
        <EmbedFrameSettings
          chart={this.props.id}
          {...config2}
          onConfirm={(s) => {
            const c = { ...this.state.config }
            c.extconfig = { ...config2, ...s }
            if (typeof window.save_dashboard === 'function') {
              this.setState({ config: c, title: s.title }, () => this.loadChartData())
            } else {
              console.log('No `save_dashboard` found :', s)
            }
          }}
        />,
      )
    })
  }
}

// ~~ 我的通知
// @see notifications.js
class MyNotification extends BaseChart {
  renderChart(data, type = 1) {
    const opComp = (
      <div className="notification-op">
        <div className="float-left">
          <div className="btn-group btn-group-sm btn-group-toggle" data-toggle="buttons">
            <label className="btn btn-secondary active" onClick={() => this.renderChart(data, 1)}>
              <input type="radio" name="__typeOfMyNotification" defaultChecked={type === 1} />
              {$L('未读')} ({data.unread.length}
              {data.unread.length >= 500 ? '+' : ''})
            </label>
            <label className="btn btn-secondary" onClick={() => this.renderChart(data, 2)}>
              <input type="radio" name="__typeOfMyNotification" defaultChecked={type === 2} />
              {$L('已读')}
            </label>
          </div>
        </div>
        <div className="float-right">
          <button
            className="btn btn-sm btn-secondary"
            type="button"
            onClick={() => {
              const that = this
              RbAlert.create($L('确认已读全部通知？'), {
                onConfirm: function () {
                  this.hide()
                  that.makeRead('ALL')
                },
              })
            }}>
            <i className="icon mdi mdi-broom"></i> {$L('已读全部')}
          </button>
        </div>
        <div className="clearfix"></div>
      </div>
    )

    const dd = type === 1 ? data.unread : data.readed
    const chartdata = (
      <RF>
        {opComp}
        <div className="rb-notifications notification-list rb-scroller">
          {dd.length === 0 ? (
            <div className="chart-undata must-center" style={{ marginTop: -15 }}>
              <i className="zmdi zmdi-notifications icon" /> {$L('暂无通知')}
            </div>
          ) : (
            <ul className="list-unstyled m-0">{dd.map((item) => this.renderItem(item))}</ul>
          )}
          {dd.length >= 500 && (
            <div className="m-2 text-center text-warning">
              <i className="mdi mdi-information-outline" /> {$L('最多显示最近 500 条')}
            </div>
          )}
        </div>
      </RF>
    )

    this.setState({ chartdata: _ChartWrapper43(chartdata, this) }, () => {
      const $scroller = $(this._$box).find('.rb-scroller').perfectScrollbar('destroy')
      $scroller.css('height', $(this._$body).height() - 34)
      dd.length > 0 && $scroller.perfectScrollbar()
    })
  }

  resize() {
    $setTimeout(
      () => {
        const $scroller = $(this._$box).find('.rb-scroller').perfectScrollbar('destroy')
        $scroller.css('height', $(this._$body).height() - 34)
        $scroller.perfectScrollbar()
      },
      400,
      `resize-chart-${this.state.id}`,
    )
  }

  renderItem(item) {
    // const append = item[6] === 30
    const append = item[5] && ~~item[5].substr(0, 3) !== 29 // 过滤审批步骤ID
    let clazz = 'notification'
    if (item[3]) clazz += ' notification-unread'
    if (append) clazz += ' append'

    return (
      <li id={item[4]} className={clazz} key={item[4]} onClick={(e) => this.makeRead(item[4], e.currentTarget)}>
        <span className="a">
          <div className="image">
            <img src={`${rb.baseUrl}/account/user-avatar/${item[0][0]}`} title={item[0][1]} alt="Avatar" />
          </div>
          <div className="notification-info">
            <div className="text" dangerouslySetInnerHTML={{ __html: item[1] }} />
            <div className="date">
              <DateShow date={item[2]} />
            </div>
          </div>
          {append && (
            <a
              href="#!/View/"
              onClick={(e) => {
                e && e.preventDefault()
                $openView(item[5])
              }}
              title={$L('查看记录')}
              className="badge link">
              {$L('查看')}
            </a>
          )}
          {item[3] && (
            <a className="read-mark text-muted">
              <i className="icon zmdi zmdi-check text-bold" /> {$L('设为已读')}
            </a>
          )}
        </span>
      </li>
    )
  }

  makeRead(id, $el) {
    $.post(`/notification/make-read?id=${id}`, () => {
      if (id === 'ALL') {
        RbHighbar.success($L('全部通知已设为已读'))
        this.loadChartData()
      } else {
        $($el).removeClass('notification-unread')
      }
    })
  }
}

// ~~ 我的常用
class MyBookmark extends BaseChart {
  renderChart(data) {
    const chartdata = (
      <RF>
        <div className="bookmarks">
          {data &&
            data.map((item, idx) => {
              let clazz = 'item ',
                title = ''
              if (item.color) clazz += $isLight(item.color) ? '' : 'dark'
              if (item.actionType === 1) title = $L('新建记录')
              else if (item.actionType === 2) title = $L('打开列表')
              else if (item.actionType === 3) title = $L('打开外部地址')

              return (
                <a key={idx} onClick={() => this._action(item)} style={{ backgroundColor: item.color }} className={clazz} title={title} data-id={item._id}>
                  <span className="icon">
                    <i className={`zmdi zmdi-${item.icon || 'texture'}`} />
                  </span>
                  {item.name && <div className="name text-break">{item.name}</div>}
                  <em className="del" title={$L('移除')} onClick={(e) => this._del(item, e)}>
                    <i className="zmdi zmdi-close" />
                  </em>
                  {item.actionParams[2] && <em className="badge" data-filter={item.actionParams[1]} />}
                </a>
              )
            })}
          <a
            onClick={() =>
              renderRbcomp(
                // eslint-disable-next-line react/jsx-no-undef
                <MyBookmarkSettings chart={this.props.id} onConfirm={() => this.loadChartData()} />,
              )
            }>
            <span className="icon">
              <i className="mdi mdi-plus" />
            </span>
            <div className="name">{$L('添加常用')}</div>
          </a>
        </div>
      </RF>
    )

    const that = this
    this.setState({ chartdata: chartdata }, () => {
      const $bs = $(this._$box)
        .find('.bookmarks')
        .sortable({
          items: '>.item',
          axis: 'x',
          containment: 'parent',
          cursor: 'move',
          forcePlaceholderSize: true,
          forceHelperSize: true,
          delay: 400,
          stop: function () {
            let dataNew = []
            $bs.find('.item').each(function () {
              let _id = $(this).data('id')
              // eslint-disable-next-line eqeqeq
              let item = that._dataLast.find((x) => x._id == _id)
              item && dataNew.push(item)
            })
            // Re-Save
            $.post(`/dashboard/builtin-chart-save?id=${that.props.id}`, JSON.stringify(dataNew), () => {
              that.loadChartData()
            })
          },
        })
        .disableSelection()

      $bs.find('em[data-filter]').each(function () {
        let $this = $(this)
        $.get(`/app/entity/filter-badge?filter=${$this.data('filter')}`, function (res) {
          if (res.data > 0) $this.text(res.data)
        })
      })
    })
    this._dataLast = data
  }

  _del(item, e) {
    $stopEvent(e, true)
    let dataNew = this._dataLast.filter((x) => x._id !== item._id)
    // Re-Save
    $.post(`/dashboard/builtin-chart-save?id=${this.props.id}`, JSON.stringify(dataNew), () => {
      this.loadChartData()
    })
  }

  _action(item) {
    if (item.actionType === 1) {
      // eslint-disable-next-line no-inner-declarations
      function _FN(_this) {
        RbFormModal.create({ title: $L('新建%s', _this.entityLabel), entity: _this.entity, icon: _this.icon, showExtraButton: true })
      }

      if (this._creates && this._creates[item.actionParams[0]]) {
        _FN(this._creates[item.actionParams[0]])
      } else {
        $.get(`/app/entity/extras/check-creates?entity=${item.actionParams[0]}`, function (res) {
          if (res.data && res.data.length) {
            _FN(res.data[0])
            this._creates = this._creates || {}
            this._creates[item.actionParams[0]] = res.data[0]
          } else {
            RbHighbar.createl('无权新建')
          }
        })
      }
    } else if (item.actionType === 2) {
      // Click to storage
      if (item.actionParams[1]) {
        $storage.set(`AdvFilter-${item.actionParams[0]}`, item.actionParams[1])
      }
      window.open(`${rb.baseUrl}/app/${item.actionParams[0]}/list`, '_blank')
    } else if (item.actionType === 3) {
      window.open(item.actionParams[0], '_blank')
    }
  }
}

// 确定图表类型
// eslint-disable-next-line no-unused-vars
const detectChart = function (conf, id) {
  // isManageable = 图表可编辑
  // editable = 仪表盘可编辑
  const props = { config: conf, id: id, title: conf.title, type: conf.type, isManageable: conf.isManageable, editable: conf.editable }

  if (conf.type === 'INDEX') {
    return <ChartIndex {...props} />
  } else if (conf.type === 'TABLE') {
    return <ChartTable {...props} />
  } else if (conf.type === 'LINE') {
    return <ChartLine {...props} />
  } else if (conf.type === 'BAR') {
    return <ChartBar {...props} />
  } else if (conf.type === 'BAR2') {
    return <ChartBar2 {...props} />
  } else if (conf.type === 'BAR3') {
    return <ChartBar3 {...props} />
  } else if (conf.type === 'PARETO') {
    return <ChartPareto {...props} />
  } else if (conf.type === 'PIE') {
    return <ChartPie {...props} />
  } else if (conf.type === 'RANK') {
    return <ChartRank {...props} />
  } else if (conf.type === 'FUNNEL') {
    return <ChartFunnel {...props} />
  } else if (conf.type === 'TREEMAP') {
    return <ChartTreemap {...props} />
  } else if (conf.type === 'DOLOR') {
    return <ChartDolor {...props} />
  } else if (conf.type === 'ApprovalList') {
    return <ApprovalList {...props} builtin />
  } else if (conf.type === 'FeedsSchedule') {
    return <FeedsSchedule {...props} builtin />
  } else if (conf.type === 'RADAR') {
    return <ChartRadar {...props} />
  } else if (conf.type === 'SCATTER') {
    return <ChartScatter {...props} />
  } else if (conf.type === 'ProjectTasks') {
    return <ProjectTasks {...props} builtin />
  } else if (conf.type === 'DataList' || conf.type === 'DATALIST2') {
    return <DataList {...props} builtin={false} />
  } else if (conf.type === 'CNMAP') {
    return <ChartCNMap {...props} />
  } else if (conf.type === 'HeadingText') {
    return <HeadingText {...props} builtin={false} />
  } else if (conf.type === 'EmbedFrame') {
    return <EmbedFrame {...props} builtin={false} />
  } else if (conf.type === 'MyNotification') {
    return <MyNotification {...props} builtin />
  } else if (conf.type === 'MyBookmark') {
    return <MyBookmark {...props} builtin />
  } else {
    return <h4 className="chart-undata must-center">{`${$L('未知图表')} [${conf.type}]`}</h4>
  }
}

// 从已有图表中选择图表
// 添加的图表会在多个仪表盘共享（本身就是一个），修改时会同步修改
// eslint-disable-next-line no-unused-vars
class ChartSelect extends RbModalHandler {
  constructor(props) {
    super(props)
    this.state = { appended: props.appended || [], tabActive: props.entity ? '#entity' : '#all' }
  }

  render() {
    let chartList = this.state.chartList || []
    if (this.state.q) {
      const q = this.state.q.toLowerCase()
      chartList = chartList.filter((item) => {
        let pinyin42
        if (window.pinyinPro) pinyin42 = window.pinyinPro.pinyin(item.title, { toneType: 'none' }).replace(/\s+/g, '')
        return item.title.toLowerCase().contains(q) || (pinyin42 && pinyin42.contains(q))
      })
    }

    return (
      <RbModal ref={(c) => (this._dlg = c)} title={$L('添加已有图表')} useScrollable>
        <div className="m-1 mb-4">
          <div className="row chart-select-wrap">
            <div className="col-3">
              <div className="search-input425">
                <input
                  type="text"
                  placeholder={$L('搜索')}
                  className="pt-0"
                  onChange={(e) => {
                    const q = e.target.value
                    $setTimeout(() => this.setState({ q: q }), 400, '_search-charts')
                  }}
                />
                <i className="zmdi zmdi-search" />
              </div>
              <div className="nav flex-column nav-pills">
                <a href="#all" onClick={this.switchTab} className={`nav-link ${this.state.tabActive === '#all' ? 'active' : ''}`}>
                  {$L('全部')}
                </a>
                {this.props.entity && (
                  <a href="#entity" onClick={this.switchTab} className={`nav-link ${this.state.tabActive === '#entity' ? 'active' : ''}`}>
                    {$L('当前实体')}
                  </a>
                )}
                <a href="#myself" onClick={this.switchTab} className={`nav-link ${this.state.tabActive === '#myself' ? 'active' : ''}`}>
                  {$L('我自己的')}
                </a>
                {!this.props.entity && (
                  <a href="#builtin" onClick={this.switchTab} className={`nav-link ${this.state.tabActive === '#builtin' ? 'active' : ''}`}>
                    {$L('内置图表')}
                  </a>
                )}
              </div>
            </div>
            <div className="col-9 pl-0">
              <div className="chart-list">
                {chartList.length === 0 && <p className="text-muted">{$L('无可用图表')}</p>}
                {chartList.map((item) => {
                  // v4.3 过滤内置
                  if (this.props.entity && item.id.includes('017-90000000000000')) return null

                  return (
                    <div key={item.id}>
                      <span className="float-left chart-icon" data-type={item.type}>
                        <i className={`mdi ${CHART_TYPE_ICONS[item.type] || 'mdi-square-outline mdi-rotate-45 text-muted'}`} />
                      </span>
                      <span className="float-left title">
                        <strong>{item.title}</strong>
                        <p className="text-muted fs-12">{item.entityLabel && <span>{item.entityLabel}</span>}</p>
                      </span>
                      <span className="float-right">
                        {this.state.appended.includes(item.id) ? (
                          <a className="btn disabled" data-id={item.id}>
                            {$L('已添加')}
                          </a>
                        ) : (
                          <a className="btn" onClick={() => this.selectChart(item)}>
                            {$L('添加')}
                          </a>
                        )}
                      </span>
                      {item.isManageable && !this.props.entity && (
                        <span className="float-right">
                          <a className="delete danger-hover" onClick={() => this.deleteChart(item.id)} title={$L('删除')}>
                            <i className="zmdi zmdi-delete" />
                          </a>
                        </span>
                      )}
                      <div className="clearfix" />
                    </div>
                  )
                })}
              </div>
            </div>
          </div>
        </div>
      </RbModal>
    )
  }

  componentDidMount() {
    this._loadCharts()
  }
  _loadCharts() {
    $.get(`/dashboard/chart-list?type=${this.state.tabActive.substr(1)}&entity=${this.props.entity || ''}`, (res) => {
      this.setState({ chartList: res.data })
    })
  }

  selectChart(item) {
    const s = this.state.appended
    s.push(item.id)
    this.setState({ appended: s })
    typeof this.props.select === 'function' && this.props.select({ ...item, chart: item.id })
  }

  deleteChart(id) {
    const that = this
    RbAlert.create(<b>{$L('确认删除此图表？')}</b>, {
      type: 'danger',
      confirmText: $L('删除'),
      confirm: function () {
        this.disabled(true)
        $.post(`/dashboard/chart-delete?id=${id}`, (res) => {
          if (res.error_code === 0) {
            this.hide()
            that._loadCharts()
          } else {
            RbHighbar.error(res.error_msg)
            this.disabled()
          }
        })
      },
    })
  }

  switchTab = (e) => {
    $stopEvent(e, true)
    const h = $(e.target).attr('href')
    this.setState({ tabActive: h }, () => this._loadCharts())
  }
}

/**
 * 对图表数据二次处理
 *
 * @param {*} chartData
 * @param {*} chartComp
 * @returns
 */
function _ChartWrapper43(chartData, chartComp) {
  if (typeof window.__LAB_CHARTWRAPPER43 !== 'function') return chartData
  const w = window.__LAB_CHARTWRAPPER43(chartData, chartComp)
  return w ? w : chartData
}
