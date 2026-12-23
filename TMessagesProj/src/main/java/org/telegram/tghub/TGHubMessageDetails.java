package org.telegram.tghub;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.TextUtils;
import android.widget.LinearLayout;

import androidx.core.widget.NestedScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Date;

/** "Подробности": what the app already knows about a message; a tap copies a line's value. */
public final class TGHubMessageDetails {

    private final Context context;
    private final Theme.ResourcesProvider resourcesProvider;
    private final LinearLayout layout;

    private TGHubMessageDetails(Context context, Theme.ResourcesProvider resourcesProvider) {
        this.context = context;
        this.resourcesProvider = resourcesProvider;
        layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(0, 0, 0, dp(8));
    }

    private void row(String label, String value) {
        row(label, value, value);
    }

    private void row(String label, String value, String copied) {
        if (TextUtils.isEmpty(value)) {
            return;
        }
        final TextDetailCell cell = new TextDetailCell(context, resourcesProvider, true, false);
        cell.setTextAndValue(value, label, false);
        cell.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 2));
        cell.setOnClickListener(v -> {
            if (AndroidUtilities.addToClipboard(copied)) {
                BulletinFactory.of(Bulletin.BulletinWindow.make(context), resourcesProvider).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
            }
        });
        layout.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    /** With seconds always, whatever "Время с секундами" says. */
    private static String date(int seconds) {
        if (seconds <= 0) {
            return null;
        }
        final Date date = new Date(seconds * 1000L);
        final LocaleController locale = LocaleController.getInstance();
        return LocaleController.formatString(R.string.formatDateAtTime, locale.getFormatterYear().format(date), locale.getFormatterDayWithSeconds().format(date));
    }

    private void count(String label, int count) {
        if (count > 0) {
            row(label, TGHubFormat.grouped(count), Integer.toString(count));
        }
    }

    private void file(TLObject attach, String name, long size, int dc) {
        row(TGHubStrings.file(), TextUtils.isEmpty(name) ? FileLoader.getAttachFileName(attach) : name);
        row(TGHubStrings.fileSize(), size > 0 ? AndroidUtilities.formatFileSize(size) : null);
        row(TGHubStrings.fileDc(), dc > 0 ? "DC " + dc : null);
    }

    static void show(ChatActivity chat, MessageObject message) {
        final Context context = chat.getParentActivity();
        if (context == null || message == null || message.messageOwner == null) {
            return;
        }
        final TLRPC.Message owner = message.messageOwner;
        final TGHubMessageDetails details = new TGHubMessageDetails(context, chat.getResourceProvider());

        details.row(TGHubStrings.messageId(), Integer.toString(message.getId()));
        details.row(TGHubStrings.sent(), date(owner.date));
        details.row(TGHubStrings.edited(), owner.edit_hide ? null : date(owner.edit_date));
        details.row(TGHubStrings.forwardedOriginalDate(), owner.fwd_from != null ? date(owner.fwd_from.date) : null);

        // A private chat's messages may come without the sender; a channel's post has none.
        final boolean secret = chat.isSecretChat();
        final TLRPC.User user = chat.getCurrentUser();
        String sender = TGHubPeerId.of(owner.from_id);
        if (sender == null && user != null) {
            sender = Long.toString(message.isOut() ? UserConfig.getInstance(message.currentAccount).getClientUserId() : user.id);
        }
        details.row(TGHubStrings.senderId(), sender);
        details.row(TGHubStrings.chatId(), secret || message.getDialogId() > 0 ? user != null ? Long.toString(user.id) : null : TGHubPeerId.of(owner.peer_id));

        details.count(TGHubStrings.views(), owner.views);
        details.count(TGHubStrings.forwards(), owner.forwards);

        final TLRPC.Document document = message.getDocument();
        if (document != null) {
            details.file(document, FileLoader.getDocumentFileName(document), document.size, document.dc_id);
        } else {
            final TLRPC.MessageMedia media = MessageObject.getMedia(owner);
            final TLRPC.Photo photo = media == null ? null : media.photo != null ? media.photo : media.webpage != null ? media.webpage.photo : null;
            final TLRPC.PhotoSize size = photo == null ? null : FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize(true), false, null, true);
            if (size != null) {
                details.file(size, null, size.size, photo.dc_id);
            }
        }

        final NestedScrollView scrollView = new NestedScrollView(context);
        scrollView.addView(details.layout);
        final BottomSheet.Builder builder = new BottomSheet.Builder(context, false, chat.getResourceProvider());
        builder.setTitle(TGHubStrings.menuItem(TGHubInterface.Option.MENU_DETAILS), true);
        builder.setCustomView(scrollView);
        chat.showDialog(builder.create());
    }
}
