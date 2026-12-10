package com.quakemind.feature.report

import com.quakemind.core.data.repository.AiAnalysisRepository
import com.quakemind.core.data.repository.IncidentRepository
import com.quakemind.core.model.GeoPoint
import com.quakemind.core.model.IncidentDraft
import com.quakemind.core.model.NlpAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.quakemind.core.model.IncidentType
import com.quakemind.core.model.Urgency
import com.quakemind.sync.scheduler.SyncScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val incidentRepo = mockk<IncidentRepository>(relaxed = true)
    private val syncScheduler = mockk<SyncScheduler>(relaxed = true)
    private val analysis = mockk<AiAnalysisRepository>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun submitIncident_savesDraftAndSchedulesSync() = runTest(testDispatcher) {
        coEvery { incidentRepo.saveIncident(any()) } returns "QM-12345678"

        coEvery { analysis.analyzeText(any()) } throws java.io.IOException("ağ yok")
        val viewModel = ReportViewModel(incidentRepo, syncScheduler, mockk(), analysis)
        viewModel.submitIncident(
            description = "Enkaz altında 2 kişi",
            type = IncidentType.DEBRIS,
            urgency = Urgency.CRITICAL,
        )

        testScheduler.advanceUntilIdle()

        coVerify { incidentRepo.saveIncident(any()) }
        verify { syncScheduler.scheduleIncidentSync() }
        assertNotNull(viewModel.state.value.lastTrackingCode)
        // Bağlantı yok: ihbar incelemesiz kaydedildi, kaybolmadı (G-02).
        coVerify { incidentRepo.saveIncident(match { it.kind == "metin" && it.analysisId == null }) }
        assertFalse(viewModel.state.value.sentWithAnalysis)
    }

    private fun sonuc(id: String) = NlpAnalysis(
        category = IncidentType.DEBRIS, locationText = "Atatürk Cad. 12", needs = listOf("su"), urgency = Urgency.CRITICAL,
        confidence = 0.9f, requiresHumanReview = false, analysisId = id, categoryLabel = "Enkaz Bildirimi", locationResolved = true,
    )

    @Test
    fun incelenen_metin_ihbara_baglanir_degisirse_baglanmaz() = runTest(testDispatcher) {
        val drafts = mutableListOf<IncidentDraft>()
        coEvery { incidentRepo.saveIncident(capture(drafts)) } returns "QM-1"
        coEvery { analysis.analyzeText("Enkaz altında 2 kişi") } returns sonuc("anl-1")
        coEvery { analysis.analyzeText("Enkaz altında 3 kişi") } returns sonuc("anl-2")
        val vm = ReportViewModel(incidentRepo, syncScheduler, mockk(), analysis)
        vm.changeText("Enkaz altında 2 kişi")
        vm.analyze("Enkaz altında 2 kişi")
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.analysisFresh)
        vm.changeText("Enkaz altında 3 kişi")
        assertFalse("metin değişti, eski inceleme bağlanmaz", vm.state.value.analysisFresh)
        vm.submitIncident(description = "Enkaz altında 3 kişi", location = GeoPoint(37.0, 37.0), locationSource = "gps")
        testScheduler.advanceUntilIdle()
        // Değişen metin gönderimde yeniden incelendi; eski anl-1 değil, anl-2 gitti.
        assertEquals("anl-2", drafts.single().analysisId)
        assertTrue(vm.state.value.sentWithAnalysis)
    }

    @Test
    fun metindeki_adres_taze_inceleme_ister() = runTest(testDispatcher) {
        val vm = ReportViewModel(incidentRepo, syncScheduler, mockk(), analysis)
        vm.changeText("Atatürk Cad. 12 enkaz var")
        vm.submitIncident(description = "Atatürk Cad. 12 enkaz var", locationSource = "metin")
        testScheduler.advanceUntilIdle()
        coVerify(exactly = 0) { incidentRepo.saveIncident(any()) }
        assertNotNull(vm.state.value.submissionError)
    }

    @Test
    fun ihtiyac_talebi_coklu_ve_kisi_sayisi() = runTest(testDispatcher) {
        val drafts = mutableListOf<IncidentDraft>()
        coEvery { incidentRepo.saveIncident(capture(drafts)) } returns "QM-2"
        val vm = ReportViewModel(incidentRepo, syncScheduler, mockk(), analysis)
        vm.submitNeed(listOf("su", "isinma", "su"), peopleCount = 4, note = "", location = GeoPoint(37.0, 37.0), locationSource = "gps", locationAccuracyMetres = 5f)
        testScheduler.advanceUntilIdle()
        val d = drafts.single()
        assertEquals("ihtiyac", d.kind)
        assertEquals(listOf("su", "isinma"), d.needs)
        assertEquals(4, d.peopleCount)
        coVerify(exactly = 0) { analysis.analyzeText(any()) }
    }
}
