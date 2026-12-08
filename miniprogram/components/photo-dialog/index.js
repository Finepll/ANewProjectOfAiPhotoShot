Component({
  properties: {
    show: { type: Boolean, value: false },
    title: { type: String, value: '' },
    content: { type: String, value: '' }
  },

  methods: {
    noop() {},

    onClose() {
      this.triggerEvent('close')
    },

    onAlbum() {
      this.triggerEvent('album')
    },

    onCamera() {
      this.triggerEvent('camera')
    }
  }
})
