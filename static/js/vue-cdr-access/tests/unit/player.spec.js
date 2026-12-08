import { shallowMount } from '@vue/test-utils'
import { createRouter, createWebHistory } from 'vue-router';
import player from '@/components/full_record/player.vue';
import displayWrapper from '@/components/displayWrapper.vue';
import { VPdfViewer } from '@vue-pdf-viewer/viewer';
import {createI18n} from 'vue-i18n';
import translations from '@/translations';
import cloneDeep from 'lodash.clonedeep';

const record = {
    containingWorkUUID: "7d6c30fe-ca72-4362-931d-e9fe28a8ec83",
    briefObject: {
        filesize: 694904,
        added: "2023-03-27T13:01:58.067Z",
        format: [
            "Image"
        ],
        title: "beez",
        type: "File",
        fileDesc: [
            "JPEG Image"
        ],
        parentCollectionName: "deansCollection",
        contentStatus: [
            "Not Described"
        ],
        rollup: "7d6c30fe-ca72-4362-931d-e9fe28a8ec83",
        objectPath: [
            {
                pid: "collections",
                name: "Content Collections Root",
                container: true
            },
            {
                pid: "353ee09f-a4ed-461e-a436-18a1bee77b01",
                name: "deansAdminUnit",
                container: true
            },
            {
                pid: "fc77a9be-b49d-4f4e-b656-1644c9e964fc",
                name: "deansCollection",
                container: true
            },
            {
                pid: "7d6c30fe-ca72-4362-931d-e9fe28a8ec83",
                name: "Bees",
                container: true
            },
            {
                pid: "4db695c0-5fd5-4abf-9248-2e115d43f57d",
                name: "beez",
                container: true
            }
        ],
        datastream: [
            "techmd_fits|text/xml|techmd_fits.xml|xml|4709|urn:sha1:5b0eabd749222a7c0bcdb92002be9fe3eff60128||",
            "original_file|image/jpeg|beez||694904|urn:sha1:0d48dadb5d61ae0d41b4998280a3c39577a2f94a||2048x1536",
            "jp2|image/jp2|4db695c0-5fd5-4abf-9248-2e115d43f57d.jp2|jp2|2189901|||",
            "event_log|application/n-triples|event_log.nt|nt|4334|urn:sha1:aabf004766f954db4ac4ab9aa0a115bb10b708b4||"
        ],
        parentCollectionId: "fc77a9be-b49d-4f4e-b656-1644c9e964fc",
        ancestorPath: [
            {
                id: "collections",
                title: "collections"
            },
            {
                id: "353ee09f-a4ed-461e-a436-18a1bee77b01",
                title: "353ee09f-a4ed-461e-a436-18a1bee77b01"
            },
            {
                id: "fc77a9be-b49d-4f4e-b656-1644c9e964fc",
                title: "fc77a9be-b49d-4f4e-b656-1644c9e964fc"
            },
            {
                id: "7d6c30fe-ca72-4362-931d-e9fe28a8ec83",
                title: "7d6c30fe-ca72-4362-931d-e9fe28a8ec83"
            }
        ],
        permissions: [
            "viewOriginal",
            "viewAccessCopies",
        ],
        groupRoleMap: {},
        id: "4db695c0-5fd5-4abf-9248-2e115d43f57d",
        updated: "2023-03-27T13:01:58.067Z",
        fileType: [
            "image/jpeg"
        ],
        status: [
            "Parent Is Embargoed",
            "Parent Has Staff-Only Access",
            "Inherited Patron Settings"
        ],
        timestamp: 1679922126871
    },
    viewerType: "clover",
    neighborList: [],
    dataFileUrl: "content/4db695c0-5fd5-4abf-9248-2e115d43f57d",
    markedForDeletion: false,
    resourceType: "File"
}

let wrapper, router;

describe('player.vue', () => {
    const i18n = createI18n({
        locale: 'en',
        fallbackLocale: 'en',
        messages: translations
    });

    beforeEach(() => {
        router = createRouter({
            history: createWebHistory(process.env.BASE_URL),
            routes: [
                {
                    path: '/record/:uuid',
                    name: 'displayRecords',
                    component: displayWrapper
                }
            ]
        });

        wrapper = shallowMount(player, {
            global: {
                plugins: [i18n, router]
            },
            props: {
                recordData: record
            }
        });
    });

    it("displays the clover viewer for A/V content", async () => {
        let updated_record = cloneDeep(record);
        updated_record.briefObject.groupRoleMap = {
            everyone: 'canViewAccessCopies'
        }
        await wrapper.setProps({
            recordData: updated_record
        });
        const cloverViewer = wrapper.find('clover-viewer');
        expect(cloverViewer.exists()).toBe(true);
        expect(cloverViewer.element.canvasOptions).toEqual({
            gestures: {
                scrollToZoom: true
            }
        });
        expect(cloverViewer.attributes('panel-labels')).toBe('{"annotations":"AI-Generated Transcripts","about":"AI-Generated Transcripts"}');
    });

    it("displays 'Transcripts' for human generated transcripts (has a transcript datastream)", async () => {
        let updated_record = cloneDeep(record);
        updated_record.briefObject.datastream = [
            "original_file|image/jpeg|beez||694904|urn:sha1:0d48dadb5d61ae0d41b4998280a3c39577a2f94a||2048x1536",
            "jp2|image/jp2|4db695c0-5fd5-4abf-9248-2e115d43f57d.jp2|jp2|2189901|||",
            "transcript|text/plain|beez_transcript.txt|txt|1234|urn:sha1:1234567890abcdef1234567890abcdef12345678||"
        ]
        await wrapper.setProps({
            recordData: updated_record
        });
        const cloverViewerLabel = wrapper.vm.cloverAnnotationsLabel;
        expect(cloverViewerLabel).toBe('{"annotations":"Transcripts","about":"Transcripts"}');
    });

    it("displays 'AI-Generated Transcripts' for AI-generated transcripts (does not have a transcript datastream)", async () => {
        const cloverViewerLabel = wrapper.vm.cloverAnnotationsLabel;
        expect(cloverViewerLabel).toBe('{"annotations":"AI-Generated Transcripts","about":"AI-Generated Transcripts"}');
    });

    it("displays a viewer for pdfs", async () => {
        let updated_record = cloneDeep(record);
        updated_record.viewerType = 'pdf';
        updated_record.viewerFileSize = 694904;
        updated_record.briefObject.datastream = [
            "techmd_fits|text/xml|techmd_fits.xml|xml|4709|urn:sha1:5b0eabd749222a7c0bcdb92002be9fe3eff60128||",
            "original_file|application/pdf|beez||694904|urn:sha1:0d48dadb5d61ae0d41b4998280a3c39577a2f94a||"
        ]
        updated_record.briefObject.groupRoleMap = {
            everyone: 'canViewOriginals'
        }
        await wrapper.setProps({
            recordData: updated_record
        });
        expect(wrapper.findComponent(VPdfViewer).exists()).toBe(true);
    });

    it("displays a pdf viewer for works with no viewable files if it has one child and its original file is a pdf", async () => {
        let updated_record = cloneDeep(record);
        updated_record.viewerType = 'pdf';
        updated_record.viewerFileSize = 694904;
        updated_record.briefObject.type = "Work";
        updated_record.briefObject.counts = { child: 1 }
        updated_record.briefObject.groupRoleMap = {
            everyone: 'canViewOriginals'
        }
        await wrapper.setProps({
            recordData: updated_record
        });
        expect(wrapper.findComponent(VPdfViewer).exists()).toBe(true);
    });

    it("does not display a pdf viewer for works with no viewable files and no viewable child works", async () => {
        let updated_record = cloneDeep(record);
        updated_record.briefObject.type = "Work";
        updated_record.briefObject.counts = { child: 1 }
        updated_record.briefObject.datastream = [
            "techmd_fits|text/xml|techmd_fits.xml|xml|4709|urn:sha1:5b0eabd749222a7c0bcdb92002be9fe3eff60128||"
        ]
        updated_record.briefObject.groupRoleMap = {
            everyone: 'canViewOriginals'
        }
        /* These two fields aren't actually returned if there are no viewable PDF files. Added here for test clarity */
        updated_record.viewerType = undefined;
        updated_record.firstChildFileInfo = undefined;
        await wrapper.setProps({
            recordData: updated_record
        });
        expect(wrapper.findComponent(VPdfViewer).exists()).toBe(false);
    });

    it("does not display viewer for pdfs larger than the max allowed size", async () => {
        let updated_record = cloneDeep(record);
        updated_record.viewerType = 'pdf';
        updated_record.briefObject.groupRoleMap = {
            everyone: 'canViewOriginals'
        }
        updated_record.briefObject.datastream[1] = 'original_file|application/pdf|beez.pdf||694904000|urn:sha1:0d48dadb5d61ae0d41b4998280a3c39577a2f94a||';
        await wrapper.setProps({
            recordData: updated_record
        });
        expect(wrapper.findComponent(VPdfViewer).exists()).toBe(false);
    });

    it("uses the streaming player for streaming files", async () => {
        let updated_record = cloneDeep(record);
        updated_record.viewerType = 'streaming';
        updated_record.briefObject.groupRoleMap = {
            everyone: 'canViewOriginals'
        }
        await wrapper.setProps({
            recordData: updated_record
        });
        expect(wrapper.findComponent({ name: 'streamingPlayer' }).exists()).toBe(true);
    })

    it("does not display a viewer if no permissions are set", async () => {
        let updated_record = cloneDeep(record);
        updated_record.viewerType = 'audio';
        updated_record.briefObject.permissions = undefined
        await wrapper.setProps({
            recordData: updated_record
        });
        expect(wrapper.findComponent({ name: 'audioPlayer' }).exists()).toBe(false);
        expect(wrapper.find('iframe').exists()).toBe(false);
    });
});