/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

/* eslint-disable no-unused-vars */

// 管理页用量统计迷你趋势图
// eslint-disable-next-line no-unused-vars
function $renderStats(data, $el, valueFormatter) {
  const xAxis = []
  const series = []
  data.forEach((item) => {
    xAxis.push(item[0])
    series.push(item[1])
  })

  const base = $clone(ECHART_BASE)
  const option = {
    ...base,
    grid: { left: 0, right: 0, top: 4, bottom: 4 },
    tooltip: {
      ...base.tooltip,
      trigger: 'axis',
      formatter: valueFormatter
        ? (params) => `${params[0].axisValue} : <b>${valueFormatter(params[0].value)}</b>`
        : '{b} : <b>{c}</b>',
    },
    xAxis: {
      show: false,
      type: 'category',
      data: xAxis,
    },
    yAxis: {
      show: false,
      type: 'value',
      splitLine: { show: false },
      cursor: 'default',
    },
    series: [
      {
        data: series,
        areaStyle: { opacity: 0.2 },
        type: 'line',
        smooth: true,
        connectNulls: true,
      },
    ],
  }

  const c = echarts.init($el.find('span')[0], 'light', {
    renderer: navigator.userAgent.match(/(iPhone|iPod|Android|ios|SymbianOS)/i) ? 'svg' : 'canvas',
  })
  c.setOption(option)
}
