<template>
    <div>
        <template v-if="recordData.viewerType === 'streaming' && hasPermission(recordData, 'viewAccessCopies')">
            <streaming-player :record-data="recordData"></streaming-player>
        </template>
        <template v-else-if="recordData.viewerType === 'clover' && hasPermission(recordData, 'viewAccessCopies')">
            <clover-viewer :iiifContent="manifestPath"
                           :canvasOptions="cloverOptions"
                           download="false"
                           high-contrast
                           :panel-labels="cloverAnnotationsLabel"
                           panel-open="false"></clover-viewer>
        </template>
        <template v-else-if="recordData.viewerType === 'pdf' && hasPermission(recordData, 'viewOriginal') && pdfFileAcceptableForDisplay">
          <div id="vpv" class="boxc-pdf-viewer">
            <VPdfViewer :src="pdfPath" initial-scale="pageWidth"/>
          </div>
        </template>
    </div>
</template>

<script>
import { initCloverI18n } from '@nulib/clover/web-components';
import { VPdfViewer, useLicense } from '@vue-pdf-viewer/viewer';
import streamingPlayer from '@/components/full_record/streamingPlayer.vue';
import permissionUtils from '../../mixins/permissionUtils';

const MAX_PDF_VIEWER_FILE_SIZE = 200000000; // ~200mb

export default {
    name: 'player',

    components: {streamingPlayer, VPdfViewer },

    mixins: [permissionUtils],

    props: {
        recordData: Object
    },

    watch: {
        /*
         * Watches the computed cloverAnnotationText value ("Transcripts" or "AI-Generated Transcripts").
         * With immediate: true, it runs once right away, then again any time that computed value changes
         * (for example after recordData/datastream updates).
         */
        cloverAnnotationText: {
            immediate: true,
            handler(label) {
                initCloverI18n({
                    resources: {
                        en: {
                            clover: {
                                informationPanelTabsAnnotations: label
                            }
                        }
                    }
                });
            }
        }
    },

    data() {
      return {
        src: '',
      };
    },

    computed: {
        pdfFileAcceptableForDisplay() {
            const file_size = this.recordData.viewerFileSize;
            // Disable viewer if the file exceeds 200mb in size
            return file_size <= MAX_PDF_VIEWER_FILE_SIZE;
        },

        baseUrl() {
            const url_info = window.location;
            const port = url_info.port !== '' ? `:${url_info.port}` : '';
            return `${url_info.hostname}${port}`;
        },

        manifestPath() {
            return `https://${this.baseUrl}/services/api/iiif/v3/${this.recordData.briefObject.id}/manifest`
        },

        cloverOptions() {
            return {
                gestures: {
                    scrollToZoom: true
                }
            }
        },

        // Human generated transcripts are stored a datastream with a prefix of "transcript|".
        // If there are no transcript files, then the transcript is AI-generated.
        cloverAnnotationText() {
            let has_human_generated_transcript = this.recordData.briefObject.datastream
                .some((datastream) => datastream.startsWith('transcript|'));
            return (has_human_generated_transcript) ? 'Transcripts' : 'AI-Generated Transcripts';
        },

        cloverAnnotationsLabel() {
            let label = this.cloverAnnotationText;
            return JSON.stringify({
                annotations: label,
                about: label
            });
        },

        pdfPath() {
            return `https://${this.baseUrl}/indexablecontent/${this.recordData.viewerPid}`;
        }
    },

    beforeMount() {
        useLicense(window.pdfViewerLicense);
    }
}
</script>

<style>
    clover-viewer {
        --clover-color-primary-muted: slategray;
    }

    .clover-template-default {
        --clover-body-height: 100vh;
    }

    .clover-title:is(h2, h3) {
        color: black;
        font-size: 1.25rem;
        font-weight: bold;
    }

    .clover-canvas {
        --clover-canvas-background: #252523;
    }

    .clover-canvas-button {
        background-color: black;
        color: white;
        &:focus,
        &:active,
        &:hover {
            background-color: #0070D9;
        }
    }

    .clover-tip {
        --clover-tip-background: initial;
        --clover-color-primary: initial;
    }

    /* Overrides bulma's block display otherwise the viewer thumbnail images are not displayed Chrome */
    clover-viewer figure {
        display: grid;
    }

    .vpv-container {
        padding-top: 25px;
    }

    .boxc-pdf-viewer {
        height: 700px;
        width: auto;
    }

    @media (max-width: 768px) {
        .boxc-pdf-viewer {
            height: 100vh;
        }
    }
</style>