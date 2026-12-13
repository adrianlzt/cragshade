<script lang="ts">
  import Router from 'svelte-spa-router'
  import MapView from './routes/MapView.svelte'
  import PanoView from './routes/PanoView.svelte'
  import Upload from './routes/upload/Upload.svelte'
  import AppInfo from './routes/AppInfo.svelte'
  import LiveView from './routes/LiveView.svelte'

  const routes = {
    '/': MapView,
    '/photo/:id': PanoView,
    '/photo/:id/edit': Upload,
    '/upload': Upload,
    '/app': AppInfo,
    '/live': LiveView,
    '*': MapView,
  }
</script>

<Router {routes} />
