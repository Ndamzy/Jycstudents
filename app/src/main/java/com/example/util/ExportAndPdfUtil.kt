package com.example.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.model.Certificate
import com.example.data.model.Enrollment
import com.example.data.model.InstitutionSettings
import com.example.data.model.JyCatalogDefaults
import com.example.data.model.Payment
import com.example.data.model.UserProfile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ExportAndPdfUtil {

  private fun getExportsDir(context: Context): File {
    val dir = File(context.cacheDir, "exports")
    if (!dir.exists()) dir.mkdirs()
    return dir
  }

  private tailrec fun findActivity(context: Context): Activity? =
    when (context) {
      is Activity -> context
      is ContextWrapper -> findActivity(context.baseContext)
      else -> null
    }

  fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent =
      Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    val chooser =
      Intent.createChooser(intent, chooserTitle).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(chooser)
  }

  fun printPdfFile(context: Context, file: File, jobName: String) {
    val activity = findActivity(context)
    val printManager = activity?.getSystemService(Context.PRINT_SERVICE) as? PrintManager
    if (printManager == null || !file.exists()) {
      shareFile(context, file, "application/pdf", jobName)
      return
    }
    val adapter =
      object : PrintDocumentAdapter() {
        override fun onLayout(
          oldAttributes: PrintAttributes?,
          newAttributes: PrintAttributes?,
          cancellationSignal: CancellationSignal?,
          callback: LayoutResultCallback,
          extras: Bundle?,
        ) {
          if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
          }
          val info =
            PrintDocumentInfo.Builder(file.name)
              .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
              .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
              .build()
          callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
          pages: Array<out PageRange>?,
          destination: ParcelFileDescriptor,
          cancellationSignal: CancellationSignal?,
          callback: WriteResultCallback,
        ) {
          try {
            FileInputStream(file).use { input ->
              FileOutputStream(destination.fileDescriptor).use { output ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } >= 0) {
                  if (cancellationSignal?.isCanceled == true) {
                    callback.onWriteCancelled()
                    return
                  }
                  output.write(buffer, 0, bytesRead)
                }
              }
            }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
          } catch (e: Exception) {
            callback.onWriteFailed(e.localizedMessage ?: "Failed to spool PDF for printing.")
          }
        }
      }
    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
  }

  fun generateStudentProfilePdf(
    context: Context,
    student: UserProfile,
    enrollments: List<Enrollment>,
    settings: InstitutionSettings,
  ): File {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas

    canvas.drawColor(Color.WHITE)
    val bannerPaint = Paint().apply { color = Color.parseColor("#0D47A1") }
    canvas.drawRect(0f, 0f, 595f, 114f, bannerPaint)

    try {
      val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_institution_logo)
      if (logoBitmap != null) {
        val whiteCard = Paint().apply { color = Color.WHITE }
        canvas.drawRoundRect(RectF(24f, 18f, 100f, 94f), 12f, 12f, whiteCard)
        canvas.drawBitmap(logoBitmap, null, RectF(28f, 22f, 96f, 90f), null)
      }
    } catch (_: Exception) {
      // Optional logo
    }

    val titlePaint =
      Paint().apply {
        color = Color.WHITE
        textSize = 19.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val subPaint =
      Paint().apply {
        color = Color.parseColor("#DBEAFE")
        textSize = 10.8f
        isAntiAlias = true
      }
    val officialPrimary = settings.contactPhone.ifBlank { JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE }
    val officialAlt = settings.alternativePhone.ifBlank { JyCatalogDefaults.OFFICIAL_ALT_PHONE }
    val officialEmail = settings.email.ifBlank { JyCatalogDefaults.OFFICIAL_EMAIL }
    val officialWebsite = settings.website.ifBlank { JyCatalogDefaults.OFFICIAL_WEBSITE }
    val officialSlogan = settings.slogan.ifBlank { JyCatalogDefaults.OFFICIAL_SLOGAN }
    val opayBank = settings.opayBankName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_BANK }
    val opayName = settings.opayAccountName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NAME }
    val opayNum = settings.opayAccountNumber.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NUMBER }

    val officialHeadOffice =
      settings.physicalAddress.ifBlank { JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS }
    val officialBranchOffice =
      settings.branchOfficeAddress.ifBlank { JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS }

    canvas.drawText(settings.institutionName, 114f, 40f, titlePaint)
    canvas.drawText("OFFICIAL STUDENT REGISTRATION CONFIRMATION SHEET", 114f, 60f, subPaint)
    canvas.drawText("$officialSlogan • Tel: $officialPrimary / $officialAlt", 114f, 78f, subPaint)
    canvas.drawText("Abuja Head Office & Nasarawa State Branch • ${settings.activeSession}", 114f, 96f, subPaint)

    // Student passport photo on top-right of body
    val passportBitmap = ImageCompressionUtil.decodeBase64ToBitmap(student.passportPhotoBase64)
    if (passportBitmap != null) {
      val framePaint =
        Paint().apply {
          color = Color.parseColor("#CBD5E1")
          style = Paint.Style.STROKE
          strokeWidth = 2f
        }
      val photoRect = RectF(452f, 128f, 558f, 234f)
      canvas.drawBitmap(passportBitmap, null, photoRect, null)
      canvas.drawRect(photoRect, framePaint)
    }

    val labelPaint =
      Paint().apply {
        color = Color.parseColor("#64748B")
        textSize = 10.2f
        isAntiAlias = true
      }
    val valuePaint =
      Paint().apply {
        color = Color.parseColor("#0F172A")
        textSize = 11.2f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val dividerPaint =
      Paint().apply {
        color = Color.parseColor("#E2E8F0")
        strokeWidth = 0.8f
      }

    val activeEnr =
      enrollments.firstOrNull { it.programmeId == student.selectedProgrammeId }
        ?: enrollments.firstOrNull()
    val totalFees = enrollments.sumOf { it.totalFeeNaira }
    val totalPaid = enrollments.sumOf { it.amountPaidNaira }
    val balance = (totalFees - totalPaid).coerceAtLeast(0L)
    val fullUpfrontRequired =
      JyCatalogDefaults.isComputerBasicsProgramme(
        programmeId = student.selectedProgrammeId,
        programmeTitle = student.selectedProgrammeTitle,
        requiresFullUpfrontFlag = activeEnr?.requiresFullUpfront == true,
      )
    val policyText =
      if (fullUpfrontRequired) "100% Full Upfront Tuition Required"
      else {
        val due =
          activeEnr?.balanceDueDate?.takeIf { it.isNotBlank() }
            ?: JyCatalogDefaults.computeBalanceDueDate(student.startDate)
        "70% Minimum Deposit • Balance Due: $due"
      }
    val effectiveStart =
      student.startDate.ifBlank { activeEnr?.startDate.orEmpty() }.ifBlank { student.registrationDate }
    val effectiveEnd =
      student.expectedEndDate.ifBlank { activeEnr?.expectedEndDate.orEmpty() }.ifBlank { "-" }
    val effectiveSession =
      student.trainingSessionLabel.ifBlank { activeEnr?.trainingSessionLabel.orEmpty() }.ifBlank { "Scheduled at Campus" }
    val effectiveLocation =
      student.trainingLocation.ifBlank { activeEnr?.trainingLocation.orEmpty() }.ifBlank { JyCatalogDefaults.LOCATION_ABUJA }
    val effectiveMode =
      student.trainingMode.ifBlank { activeEnr?.trainingMode.orEmpty() }.ifBlank { JyCatalogDefaults.MODE_PHYSICAL }
    val trainingStatusLabel =
      JyCatalogDefaults.formatTrainingStatusLabel(
        student.trainingStatus.ifBlank { activeEnr?.trainingStatus }
      ).uppercase(Locale.getDefault())
    val practicalsTotal = activeEnr?.practicalAssignmentsTotal ?: 0
    val practicalsDone = maxOf(student.practicalAssignmentsCompleted, activeEnr?.practicalAssignmentsCompleted ?: 0)
    val practicalsText =
      if (practicalsTotal > 0) "$practicalsDone / $practicalsTotal Practicals • Progress ${student.courseProgressPercent}%"
      else "${student.courseProgressPercent}%"

    val nokRelation =
      if (student.nextOfKinRelationship.isNotBlank()) " [${student.nextOfKinRelationship}]" else ""
    val academicSummary =
      listOf(student.highestQualification, student.academicStatus, student.institutionName)
        .filter { it.isNotBlank() }
        .joinToString(" • ")
        .ifBlank { student.computerKnowledgeLevel }

    val rows =
      listOf(
        "Registration Number" to student.studentIdNumber,
        "Full Name & Gender" to "${student.fullName} (${student.gender} • DOB: ${student.dateOfBirth})",
        "Phone / WhatsApp" to
          "${student.phoneNumber}${if (student.whatsappNumber.isNotBlank()) " / WA: ${student.whatsappNumber}" else ""}",
        "Email & Nationality" to "${student.email} (${student.nationality.ifBlank { "Nigerian" }})",
        "NIN Verification" to
          if (student.ninVerified) "Verified (${JyCatalogDefaults.maskNinLast4(student.ninLast4)})"
          else "Pending Legacy Verification",
        "Address" to student.residentialAddress.take(54),
        "State / LGA" to "${student.stateOfOrigin}${if (student.localGovernmentArea.isNotBlank()) " / ${student.localGovernmentArea}" else ""}",
        "Academic Background" to academicSummary.take(54),
        "Next of Kin" to "${student.nextOfKin}$nokRelation • ${student.nextOfKinPhone}",
        "Guardian (If Minor)" to
          if (student.guardianName.isNotBlank()) "${student.guardianName} (${student.guardianPhone})" else "-",
        "Selected Course" to
          "${student.selectedProgrammeTitle} (${student.trainingLevel}${if (student.trainingDuration.isNotBlank()) " • ${student.trainingDuration}" else ""})",
        "Campus & Mode" to "$effectiveLocation • $effectiveMode",
        "Training Session" to effectiveSession.take(54),
        "Training Dates" to "Start: $effectiveStart  ->  Expected End: $effectiveEnd",
        "Training Status" to "$trainingStatusLabel • Approval: ${student.approvalStatus.uppercase()} / Account: ${student.status.uppercase()}",
        "Practicals & Progress" to practicalsText,
        "Tuition Policy" to policyText,
        "Tuition Balance" to "Fee: ${JyCatalogDefaults.formatNaira(totalFees)} • Paid: ${JyCatalogDefaults.formatNaira(totalPaid)} • Bal: ${JyCatalogDefaults.formatNaira(balance)}",
        "Official OPay Account" to "$opayName • $opayNum ($opayBank)",
        "Declaration Accepted" to
          if (student.declarationAccepted) "Accepted & Confirmed on ${student.registrationDate}"
          else "Registered on ${student.registrationDate}",
      )

    var y = 142f
    rows.forEachIndexed { idx, (label, value) ->
      val maxWidthX = if (idx < 4 && passportBitmap != null) 438f else 562f
      val maxChars = if (idx < 4 && passportBitmap != null) 34 else 54
      canvas.drawText(label, 28f, y, labelPaint)
      canvas.drawText(value.ifBlank { "-" }.take(maxChars), 182f, y, valuePaint)
      canvas.drawLine(28f, y + 7.5f, maxWidthX, y + 7.5f, dividerPaint)
      y += 29.5f
    }

    val footerPaint =
      Paint().apply {
        color = Color.parseColor("#475569")
        textSize = 9.6f
        isAntiAlias = true
      }
    canvas.drawText(
      "Head Office (FCT Abuja): ${officialHeadOffice.take(78)}",
      28f,
      752f,
      footerPaint,
    )
    canvas.drawText(
      "Branch Office (Nasarawa): ${officialBranchOffice.take(78)}",
      28f,
      768f,
      footerPaint,
    )
    canvas.drawText(
      "Call/WhatsApp: $officialPrimary • Alt: $officialAlt • $officialEmail • $officialWebsite",
      28f,
      784f,
      footerPaint,
    )
    canvas.drawText(
      "Generated on ${SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date())} • $officialSlogan",
      28f,
      800f,
      footerPaint,
    )

    doc.finishPage(page)
    val safeId = student.studentIdNumber.ifBlank { student.fullName }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val outFile = File(getExportsDir(context), "JYC_Student_${safeId}.pdf")
    FileOutputStream(outFile).use { doc.writeTo(it) }
    doc.close()
    return outFile
  }

  fun generateInvoicePdf(
    context: Context,
    customerName: String,
    customerPhone: String,
    invoiceNumber: String,
    serviceTitle: String,
    serviceCategory: String,
    requestNumber: String,
    totalFeeNaira: Long,
    amountPaidNaira: Long,
    invoiceDate: String,
    settings: InstitutionSettings,
  ): File {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas

    val officialPrimary = settings.contactPhone.ifBlank { JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE }
    val officialAlt = settings.alternativePhone.ifBlank { JyCatalogDefaults.OFFICIAL_ALT_PHONE }
    val officialEmail = settings.email.ifBlank { JyCatalogDefaults.OFFICIAL_EMAIL }
    val officialWebsite = settings.website.ifBlank { JyCatalogDefaults.OFFICIAL_WEBSITE }
    val officialAddress =
      settings.physicalAddress.ifBlank { JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS }
    val officialBranchAddress =
      settings.branchOfficeAddress.ifBlank { JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS }
    val officialSlogan = settings.slogan.ifBlank { JyCatalogDefaults.OFFICIAL_SLOGAN }
    val opayBank = settings.opayBankName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_BANK }
    val opayName = settings.opayAccountName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NAME }
    val opayNum = settings.opayAccountNumber.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NUMBER }
    val balanceNaira = (totalFeeNaira - amountPaidNaira).coerceAtLeast(0L)

    canvas.drawColor(Color.WHITE)
    val bannerPaint = Paint().apply { color = Color.parseColor("#0D47A1") }
    canvas.drawRect(0f, 0f, 595f, 132f, bannerPaint)

    try {
      val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_institution_logo)
      if (logoBitmap != null) {
        val whiteCard = Paint().apply { color = Color.WHITE }
        canvas.drawRoundRect(RectF(24f, 22f, 102f, 100f), 12f, 12f, whiteCard)
        canvas.drawBitmap(logoBitmap, null, RectF(28f, 26f, 98f, 96f), null)
      }
    } catch (_: Exception) {
      // Optional logo
    }

    val titlePaint =
      Paint().apply {
        color = Color.WHITE
        textSize = 21f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val subPaint =
      Paint().apply {
        color = Color.parseColor("#DBEAFE")
        textSize = 11f
        isAntiAlias = true
      }
    canvas.drawText(settings.institutionName, 116f, 44f, titlePaint)
    canvas.drawText("OFFICIAL SERVICE & TRAINING INVOICE", 116f, 66f, subPaint)
    canvas.drawText("$officialSlogan", 116f, 84f, subPaint)
    canvas.drawText("Tel/WhatsApp: $officialPrimary • Alt: $officialAlt • $officialEmail", 116f, 102f, subPaint)
    canvas.drawText(officialAddress.take(74), 116f, 118f, subPaint)

    val labelPaint =
      Paint().apply {
        color = Color.parseColor("#64748B")
        textSize = 12f
        isAntiAlias = true
      }
    val valuePaint =
      Paint().apply {
        color = Color.parseColor("#0F172A")
        textSize = 13.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val dividerPaint =
      Paint().apply {
        color = Color.parseColor("#E2E8F0")
        strokeWidth = 1f
      }

    val rows =
      listOf(
        "Invoice Number" to invoiceNumber.ifBlank { "INV-JY" },
        "Request / Enrolment ID" to requestNumber.ifBlank { "-" },
        "Invoice Date" to invoiceDate.ifBlank { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) },
        "Customer / Student" to customerName.ifBlank { "JY-Computers Client" },
        "Customer Phone" to customerPhone.ifBlank { "-" },
        "Service / Programme" to serviceTitle,
        "Service Category" to serviceCategory.ifBlank { "JY-Computers Services" },
        "Total Fee" to JyCatalogDefaults.formatNaira(totalFeeNaira),
        "Amount Paid (Confirmed)" to JyCatalogDefaults.formatNaira(amountPaidNaira),
        "Balance Payable" to JyCatalogDefaults.formatNaira(balanceNaira),
      )

    var y = 172f
    rows.forEach { (label, value) ->
      canvas.drawText(label, 36f, y, labelPaint)
      canvas.drawText(value, 228f, y, valuePaint)
      canvas.drawLine(36f, y + 12f, 559f, y + 12f, dividerPaint)
      y += 40f
    }

    val boxPaint =
      Paint().apply {
        color = Color.parseColor("#EFF6FF")
      }
    val boxBorderPaint =
      Paint().apply {
        color = Color.parseColor("#1D4ED8")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
      }
    val boxRect = RectF(36f, 592f, 559f, 706f)
    canvas.drawRoundRect(boxRect, 12f, 12f, boxPaint)
    canvas.drawRoundRect(boxRect, 12f, 12f, boxBorderPaint)

    val boxHeadPaint =
      Paint().apply {
        color = Color.parseColor("#0D3B66")
        textSize = 13.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val boxBodyPaint =
      Paint().apply {
        color = Color.parseColor("#1E293B")
        textSize = 11.5f
        isAntiAlias = true
      }
    canvas.drawText("OFFICIAL BUSINESS PAYMENT ACCOUNT", 52f, 616f, boxHeadPaint)
    canvas.drawText("Bank: $opayBank   |   Account Name: $opayName", 52f, 640f, boxBodyPaint)
    canvas.drawText("Account Number: $opayNum", 52f, 660f, boxHeadPaint)
    canvas.drawText("Submit your transfer reference in the JY-Computers App for verification.", 52f, 684f, boxBodyPaint)

    val footerPaint =
      Paint().apply {
        color = Color.parseColor("#475569")
        textSize = 10f
        isAntiAlias = true
      }
    canvas.drawText(
      "Website: $officialWebsite • Email: $officialEmail • Call/WhatsApp: $officialPrimary • Alt: $officialAlt",
      36f,
      740f,
      footerPaint,
    )
    canvas.drawText(
      "Head Office (FCT Abuja): $officialAddress",
      36f,
      758f,
      footerPaint,
    )
    canvas.drawText(
      "Branch Office (Nasarawa State): $officialBranchAddress",
      36f,
      776f,
      footerPaint,
    )
    canvas.drawText(
      "${settings.institutionName} — $officialSlogan",
      36f,
      796f,
      footerPaint,
    )

    doc.finishPage(page)
    val safeInv = invoiceNumber.ifBlank { requestNumber }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val outFile = File(getExportsDir(context), "Invoice_${safeInv}.pdf")
    FileOutputStream(outFile).use { doc.writeTo(it) }
    doc.close()
    return outFile
  }

  fun generateCertificatePdf(
    context: Context,
    certificate: Certificate,
    settings: InstitutionSettings,
  ): File {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(842, 595, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas: Canvas = page.canvas

    canvas.drawColor(Color.WHITE)
    val outerBorder =
      Paint().apply {
        color = Color.parseColor("#0D3B66")
        style = Paint.Style.STROKE
        strokeWidth = 10f
      }
    val innerBorder =
      Paint().apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.STROKE
        strokeWidth = 3f
      }
    canvas.drawRect(24f, 24f, 818f, 571f, outerBorder)
    canvas.drawRect(36f, 36f, 806f, 559f, innerBorder)

    try {
      val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_institution_logo)
      if (logoBitmap != null) {
        canvas.drawBitmap(logoBitmap, null, RectF(64f, 52f, 144f, 132f), null)
      }
    } catch (_: Exception) {
      // Optional logo
    }

    val headerPaint =
      Paint().apply {
        color = Color.parseColor("#0D3B66")
        textSize = 26f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText(settings.institutionName.uppercase(Locale.getDefault()), 421f, 92f, headerPaint)

    val mottoPaint =
      Paint().apply {
        color = Color.parseColor("#475569")
        textSize = 12f
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText(settings.motto, 421f, 114f, mottoPaint)

    try {
      val sealBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_certificate_seal)
      if (sealBitmap != null) {
        val dest = RectF(660f, 395f, 770f, 505f)
        canvas.drawBitmap(sealBitmap, null, dest, null)
      }
    } catch (_: Exception) {
      // Optional bitmap
    }

    val titlePaint =
      Paint().apply {
        color = Color.parseColor("#1565C0")
        textSize = 34f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText("CERTIFICATE OF COMPLETION", 421f, 172f, titlePaint)

    val bodyPaint =
      Paint().apply {
        color = Color.parseColor("#1E293B")
        textSize = 16f
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText("This is to certify that", 421f, 215f, bodyPaint)

    val namePaint =
      Paint().apply {
        color = Color.parseColor("#0D3B66")
        textSize = 30f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText(certificate.studentName, 421f, 260f, namePaint)

    val idPaint =
      Paint().apply {
        color = Color.parseColor("#64748B")
        textSize = 13f
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText("Student ID: ${certificate.studentIdNumber}", 421f, 285f, idPaint)

    canvas.drawText("has successfully completed all requirements for the training programme in", 421f, 322f, bodyPaint)

    val progPaint =
      Paint().apply {
        color = Color.parseColor("#0F172A")
        textSize = 22f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText(certificate.programmeTitle, 421f, 356f, progPaint)
    val durationLocLine =
      listOfNotNull(
        certificate.courseDuration.takeIf { it.isNotBlank() }?.let { "Duration: $it" },
        certificate.trainingLocation.takeIf { it.isNotBlank() },
      ).joinToString(" • ")
    if (durationLocLine.isNotBlank()) {
      canvas.drawText(durationLocLine, 421f, 382f, idPaint)
      canvas.drawText("Awarded on ${certificate.graduationDate}", 421f, 408f, bodyPaint)
    } else {
      canvas.drawText("Awarded on ${certificate.graduationDate}", 421f, 392f, bodyPaint)
    }

    val linePaint =
      Paint().apply {
        color = Color.parseColor("#0D3B66")
        strokeWidth = 1.5f
      }
    canvas.drawLine(90f, 480f, 310f, 480f, linePaint)
    val sigNamePaint =
      Paint().apply {
        color = Color.parseColor("#0F172A")
        textSize = 14f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
      }
    canvas.drawText(certificate.signatoryName, 200f, 502f, sigNamePaint)
    canvas.drawText(certificate.signatoryTitle, 200f, 520f, mottoPaint)

    val verifyPaint =
      Paint().apply {
        color = Color.parseColor("#334155")
        textSize = 11f
        textAlign = Paint.Align.LEFT
        isAntiAlias = true
      }
    canvas.drawText("Verification No: ${certificate.verificationCode}", 60f, 542f, verifyPaint)

    doc.finishPage(page)
    val safeName = certificate.studentIdNumber.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val outFile = File(getExportsDir(context), "JYC_Certificate_${safeName}.pdf")
    FileOutputStream(outFile).use { doc.writeTo(it) }
    doc.close()
    return outFile
  }

  fun generatePaymentReceiptPdf(
    context: Context,
    payment: Payment,
    settings: InstitutionSettings,
  ): File {
    require(payment.status == "approved") {
      "Official receipts are only generated for confirmed (approved) payments."
    }

    val officialPrimary = settings.contactPhone.ifBlank { JyCatalogDefaults.OFFICIAL_PRIMARY_PHONE }
    val officialAlt = settings.alternativePhone.ifBlank { JyCatalogDefaults.OFFICIAL_ALT_PHONE }
    val officialEmail = settings.email.ifBlank { JyCatalogDefaults.OFFICIAL_EMAIL }
    val officialWebsite = settings.website.ifBlank { JyCatalogDefaults.OFFICIAL_WEBSITE }
    val officialAddress =
      settings.physicalAddress.ifBlank { JyCatalogDefaults.OFFICIAL_HEAD_OFFICE_ADDRESS }
    val officialBranchAddress =
      settings.branchOfficeAddress.ifBlank { JyCatalogDefaults.OFFICIAL_BRANCH_OFFICE_ADDRESS }
    val officialSlogan = settings.slogan.ifBlank { JyCatalogDefaults.OFFICIAL_SLOGAN }
    val opayBank = settings.opayBankName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_BANK }
    val opayName = settings.opayAccountName.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NAME }
    val opayNum = settings.opayAccountNumber.ifBlank { JyCatalogDefaults.OFFICIAL_OPAY_ACCOUNT_NUMBER }

    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas

    canvas.drawColor(Color.WHITE)
    val bannerPaint = Paint().apply { color = Color.parseColor("#0D47A1") }
    canvas.drawRect(0f, 0f, 595f, 130f, bannerPaint)

    try {
      val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.img_institution_logo)
      if (logoBitmap != null) {
        val whiteCard = Paint().apply { color = Color.WHITE }
        canvas.drawRoundRect(RectF(24f, 22f, 98f, 96f), 12f, 12f, whiteCard)
        canvas.drawBitmap(logoBitmap, null, RectF(28f, 26f, 94f, 92f), null)
      }
    } catch (_: Exception) {
      // Optional logo
    }

    val titlePaint =
      Paint().apply {
        color = Color.WHITE
        textSize = 21f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val subPaint =
      Paint().apply {
        color = Color.parseColor("#DBEAFE")
        textSize = 11f
        isAntiAlias = true
      }
    canvas.drawText(settings.institutionName, 114f, 44f, titlePaint)
    canvas.drawText("OFFICIAL CONFIRMED PAYMENT RECEIPT", 114f, 66f, subPaint)
    canvas.drawText("$officialSlogan", 114f, 84f, subPaint)
    canvas.drawText("Call/WhatsApp: $officialPrimary • Alt: $officialAlt", 114f, 102f, subPaint)
    canvas.drawText(officialAddress.take(72), 114f, 118f, subPaint)

    val labelPaint =
      Paint().apply {
        color = Color.parseColor("#64748B")
        textSize = 11.5f
        isAntiAlias = true
      }
    val valuePaint =
      Paint().apply {
        color = Color.parseColor("#0F172A")
        textSize = 13f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }

    val dateStr =
      payment.paymentDate.ifBlank {
        payment.createdAt?.toDate()?.let {
          SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(it)
        } ?: SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
      }

    val methodLabel =
      when (payment.method) {
        "opay_transfer" -> "OPay Direct Business Transfer ($opayNum)"
        "bank_transfer" -> "Bank Transfer (${payment.senderBank.ifBlank { "Nigerian Bank" }} -> $opayBank)"
        "cash" -> "Cash / Office Payment"
        else -> "Online Payment Gateway"
      }

    val rows =
      listOf(
        "Transaction Reference" to payment.reference,
        "Invoice / Request No." to
          listOf(payment.invoiceNumber, payment.requestNumber).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "-" },
        "Payer Name" to payment.studentName,
        "Student / Client ID" to payment.studentIdNumber,
        "Course / Service" to payment.programmeTitle,
        "Service Category" to payment.serviceCategory.ifBlank { "Training Courses" },
        "Payment Method" to methodLabel,
        "Sender / Bank" to
          listOf(payment.senderName, payment.senderBank).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "-" },
        "Amount Paid" to JyCatalogDefaults.formatNaira(payment.amountNaira),
        "Payment Status" to payment.status.uppercase(Locale.getDefault()),
        "Payment Date" to dateStr,
        "Verified By" to payment.verifiedByName.ifBlank { "JY-Computers Finance Desk" },
        "Remarks" to payment.adminRemarks.ifBlank { "Verified & Confirmed Payment" },
      )

    var y = 166f
    val dividerPaint =
      Paint().apply {
        color = Color.parseColor("#E2E8F0")
        strokeWidth = 1f
      }
    rows.forEach { (label, value) ->
      canvas.drawText(label, 36f, y, labelPaint)
      canvas.drawText(value.take(46), 218f, y, valuePaint)
      canvas.drawLine(36f, y + 11f, 559f, y + 11f, dividerPaint)
      y += 38f
    }

    val footerPaint =
      Paint().apply {
        color = Color.parseColor("#475569")
        textSize = 9.8f
        isAntiAlias = true
      }
    canvas.drawText(
      "Official Bank: $opayBank • Account Name: $opayName ($opayNum)",
      36f,
      732f,
      footerPaint,
    )
    canvas.drawText(
      "Call/WhatsApp: $officialPrimary • Alt Call: $officialAlt • $officialEmail • $officialWebsite",
      36f,
      750f,
      footerPaint,
    )
    canvas.drawText(
      "Head Office (FCT Abuja): $officialAddress",
      36f,
      768f,
      footerPaint,
    )
    canvas.drawText(
      "Branch Office (Nasarawa State): $officialBranchAddress",
      36f,
      786f,
      footerPaint,
    )
    canvas.drawText(
      "${settings.institutionName} • $officialSlogan",
      36f,
      804f,
      footerPaint,
    )

    doc.finishPage(page)
    val safeRef = payment.reference.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    val outFile = File(getExportsDir(context), "Receipt_${safeRef}.pdf")
    FileOutputStream(outFile).use { doc.writeTo(it) }
    doc.close()
    return outFile
  }

  fun generateReportPdf(
    context: Context,
    reportTitle: String,
    headers: List<String>,
    rows: List<List<String>>,
    settings: InstitutionSettings,
  ): File {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
    var page = doc.startPage(pageInfo)
    var canvas = page.canvas

    val headerPaint =
      Paint().apply {
        color = Color.parseColor("#0D47A1")
        textSize = 18f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }
    val metaPaint =
      Paint().apply {
        color = Color.parseColor("#475569")
        textSize = 11f
        isAntiAlias = true
      }
    val rowPaint =
      Paint().apply {
        color = Color.parseColor("#0F172A")
        textSize = 10f
        isAntiAlias = true
      }
    val colHeaderPaint =
      Paint().apply {
        color = Color.parseColor("#0D47A1")
        textSize = 10.5f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAntiAlias = true
      }

    canvas.drawText("${settings.institutionName} — $reportTitle", 32f, 48f, headerPaint)
    canvas.drawText(
      "Generated: ${SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date())} • Total rows: ${rows.size}",
      32f,
      68f,
      metaPaint,
    )

    val colWidth = (530f / headers.size.coerceAtLeast(1))
    var y = 105f
    headers.forEachIndexed { idx, h ->
      canvas.drawText(h.take(18), 32f + idx * colWidth, y, colHeaderPaint)
    }
    y += 22f

    rows.forEach { row ->
      if (y > 790f) {
        doc.finishPage(page)
        page = doc.startPage(pageInfo)
        canvas = page.canvas
        y = 50f
      }
      row.forEachIndexed { idx, cell ->
        canvas.drawText(cell.take(20), 32f + idx * colWidth, y, rowPaint)
      }
      y += 20f
    }

    doc.finishPage(page)
    val slug = reportTitle.lowercase(Locale.getDefault()).replace(Regex("[^a-z0-9]+"), "_")
    val outFile = File(getExportsDir(context), "JYC_${slug}.pdf")
    FileOutputStream(outFile).use { doc.writeTo(it) }
    doc.close()
    return outFile
  }

  fun generateCsvReport(
    context: Context,
    reportTitle: String,
    headers: List<String>,
    rows: List<List<String>>,
  ): File {
    val slug = reportTitle.lowercase(Locale.getDefault()).replace(Regex("[^a-z0-9]+"), "_")
    val outFile = File(getExportsDir(context), "JYC_${slug}.csv")
    val sb = StringBuilder()
    sb.appendLine(headers.joinToString(",") { escapeCsv(it) })
    rows.forEach { row -> sb.appendLine(row.joinToString(",") { escapeCsv(it) }) }
    outFile.writeText(sb.toString())
    return outFile
  }

  private fun escapeCsv(value: String): String {
    val escaped = value.replace("\"", "\"\"")
    return "\"$escaped\""
  }
}
