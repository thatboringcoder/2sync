#include <QtWidgets>
#include <functional>

using Object = QJsonObject;
using Callback = std::function<void(QJsonValue)>;
static const QString library = QDir::homePath() + "/2sync Drive";
static const QString folderMime = "application/vnd.google-apps.folder";
static QIcon icon(const QString &name) { return QIcon::fromTheme(name); }
static QString bytes(qint64 n) { return QLocale().formattedDataSize(n, 1); }
static QString field(const Object &obj, const QString &key) { return obj[key].toString(); }
static QString workerPath() {
    return QCoreApplication::applicationDirPath() + "/worker.py";
}
static void dolphin(const QString &path = library, bool select = false) {
    QStringList args;
    if (select) args << "--select";
    args << path;
    QProcess::startDetached("dolphin", args);
}
static QPushButton *button(const QString &image, const QString &name, QBoxLayout *layout,
                           std::function<void()> fn) {
    auto *b = new QPushButton(icon(image), name);
    layout->addWidget(b);
    QObject::connect(b, &QPushButton::clicked, b, fn);
    return b;
}
static QLabel *label(const QString &text, int extra = 0) {
    auto *l = new QLabel(text);
    l->setTextFormat(Qt::PlainText);
    auto f = l->font();
    f.setPointSizeF(f.pointSizeF() + extra);
    if (extra) f.setBold(true);
    l->setFont(f);
    return l;
}

class Window : public QWidget {
    enum View { Drive, Saved, Offline, Folders };
    QListWidget *nav = new QListWidget;
    QLineEdit *search = new QLineEdit;
    QTreeWidget *files = new QTreeWidget;
    QLabel *title = label("", 4), *hint = label(""), *message = label("");
    QLabel *empty = label(""), *art = label(""), *intro = label("", 5);
    QStackedWidget *content = new QStackedWidget;
    QProgressBar *bar = new QProgressBar;
    QPushButton *account, *back, *open, *save, *pin, *remove, *sync, *toggle, *unlink, *link;
    QPushButton *stop, *upload, *uploadFolder, *updates, *url, *connectBtn, *guide;
    QProcess *job = nullptr;
    Object state;
    QStringList pending;
    QList<QPair<QString,QString>> stack{{"root", "My Drive"}};
    bool signedIn = false;
    QTimer poll;
    int view() const { return nav->currentRow(); }
    Object current() const {
        return files->currentItem() ? files->currentItem()->data(0, Qt::UserRole).toJsonObject() : Object{};
    }
    bool confirm(const QString &caption, const QString &body) {
        QMessageBox box(QMessageBox::Question, caption, body,
                        QMessageBox::Ok | QMessageBox::Cancel, this);
        box.setTextFormat(Qt::PlainText);
        box.setDefaultButton(QMessageBox::Cancel);
        return box.exec() == QMessageBox::Ok;
    }
    void fail(const QString &err) {
        message->setText(err);
        message->setToolTip(err);
        if (!files->topLevelItemCount()) empty->setText(err);
    }
    void busy(bool enabled, bool cancellable) {
        for (auto *w : QList<QWidget*>{nav,files,account,back,open,save,pin,remove,sync,
                                     toggle,unlink,link,upload,uploadFolder,updates,url,connectBtn})
            w->setEnabled(!enabled);
        stop->setVisible(enabled && cancellable);
        bar->setVisible(enabled && cancellable);
        bar->setRange(0,0);
        if (!enabled) actions();
    }
    void run(QString op, QString arg, Callback done, QString name = {}) {
        if (job) return;
        auto *proc = new QProcess(this);
        job = proc;
        proc->setProperty("updating",op=="update");
        bool transfer = QStringList{"url","upload","folder","free","pin","play","list"}.contains(op);
        busy(true, transfer);
        QString activity = QMap<QString,QString>{{"url","Saving to Drive"},{"upload","Uploading"},{"folder","Uploading folder"},
            {"pin","Downloading offline copy"},{"play","Playing in mpv"},{"list","Reading Drive"},
            {"free","Verifying both copies"}}.value(op, "Working");
        if (op=="update") message->setText("Checking for KDE updates…");
        if (transfer) message->setText(activity + "…");
        if (op=="play") { intro->hide(); art->hide(); connectBtn->hide(); guide->hide();
            empty->setText("Streaming in mpv. Keep this window open during playback."); }
        if (op=="list") {
            nav->setEnabled(true);
            proc->setProperty("listing",true);
            empty->setText("Reading Drive…");
        }
        auto result = std::make_shared<Object>();
        auto drain = [=,this]{
            while (proc->canReadLine()) {
                auto obj = QJsonDocument::fromJson(proc->readLine()).object();
                if (obj.contains("done")) {
                    auto n = obj["done"].toInteger(), total = obj["total"].toInteger();
                    QString detail=activity;
                    if (obj.contains("index")) {
                        detail=QString("File %1 of %2 · %3").arg(obj["index"].toInt()).arg(obj["count"].toInt())
                            .arg(fontMetrics().elidedText(field(obj,"file"),Qt::ElideMiddle,245));
                        message->setToolTip(field(obj,"file"));
                    }
                    message->setText(detail + " · " + bytes(n) + (total ? " of " + bytes(total) : ""));
                    if (total) { bar->setRange(0,1000); bar->setValue(int(1000.0*n/total)); }
                } else *result = obj;
            }
        };
        connect(proc, &QProcess::readyReadStandardOutput, this, drain);
        connect(proc, &QProcess::finished, this, [=,this](int, QProcess::ExitStatus){
            drain();
            job = nullptr;
            proc->deleteLater();
            busy(false,false);
            if (proc->property("cancel").toBool()) {
                if (proc->property("navigate").toBool()) return reload();
                message->setText(op=="url" || op=="upload" || op=="folder" ? "Stopped. Check Drive before retrying an upload." : "Stopped.");
                if (op=="list") empty->setText("Refresh to load Drive files.");
                return;
            }
            if (!result->contains("result")) {
                if (op=="status" && pending.value(0)=="--open") {
                    auto path = pending.value(1);
                    pending.clear();
                    run("resolve",path,[this](QJsonValue v){activate(v.toObject());});
                    return;
                }
                auto error = field(*result,"error");
                fail(error.isEmpty() ? "Miralier could not complete this action." : error);
                return;
            }
            done(result->value("result"));
        });
        proc->start("/usr/bin/python3", {"-B", "-E", "-s", workerPath()});
        if (!proc->waitForStarted(1500)) {
            job = nullptr;
            proc->deleteLater();
            busy(false,false);
            fail("Could not launch Python 3.");
            return;
        }
        proc->write(QJsonDocument(Object{{"op",op},{"arg",arg},{"name",name}}).toJson(QJsonDocument::Compact)+"\n");
        proc->closeWriteChannel();
    }
    void accountSetup() {
        if (signedIn) return;
        auto auth = [this]{
            QDesktopServices::openUrl(QUrl(field(state,"authUrl")));
            message->setText("Finish signing in with Google in your browser.");
            poll.start(3000);
        };
        if (state["credentials"].toBool()) return auth();
        auto file = QFileDialog::getOpenFileName(this,"Choose Google Desktop OAuth credentials",
                     QStandardPaths::writableLocation(QStandardPaths::DownloadLocation),"JSON files (*.json)");
        if (!file.isEmpty()) run("credentials",file,[auth](QJsonValue){ auth(); });
    }
    void status(bool checking = false) {
        if (job) return;
        run("status","",[=,this](QJsonValue response){
            state = response.toObject();
            signedIn = state["auth"].toBool();
            account->setText(signedIn ? "Connected" : "Connect Google Drive…");
            account->setIcon(icon(signedIn ? "emblem-checked" : "network-connect"));
            account->setEnabled(!signedIn);
            if (signedIn) poll.stop();
            if (checking && !signedIn) return;
            if (!pending.isEmpty()) {
                auto cmd = pending[0], arg = pending.value(1);
                if (!signedIn && cmd != "--open" && cmd != "--free" && cmd != "--pin") {
                    reload();
                    return;
                }
                pending.clear();
                if (cmd == "--sync") return syncPath(arg);
                if (cmd == "--open" || cmd=="--free" || cmd=="--pin") {
                    connectBtn->hide(); guide->hide(); art->hide(); intro->hide();
                    empty->setText("Opening Miralier Drive…");
                }
                if (cmd == "--upload") return sendFile(arg);
                if (cmd == "--upload-folder") return sendFolder(arg);
                if (cmd == "--url") return sendUrl();
                run("resolve",arg,[=,this](QJsonValue item){
                    if (cmd == "--open") activate(item.toObject());
                    else change(cmd == "--pin" ? "pin" : "free", item.toObject());
                });
                return;
            }
            reload();
        });
    }
    void actions() {
        auto obj = current();
        bool has = !obj.isEmpty(), folder = view()==Folders, dir = field(obj,"mimeType")==folderMime;
        bool local = !field(obj,"local").isEmpty();
        open->setVisible(has);
        open->setText(folder || dir ? "Open folder" : local ? "Open offline copy" : "Stream");
        open->setEnabled(folder || dir || local || media(obj));
        save->setVisible(has && !dir && view()==Drive);
        pin->setVisible(has && !dir && !folder && !local);
        remove->setVisible(has && !folder && local);
        sync->setVisible(folder && has && obj["enabled"].toBool());
        toggle->setVisible(folder && has);
        toggle->setText(obj["enabled"].toBool() ? "Pause" : "Resume");
        unlink->setVisible(folder && has);
        link->setVisible(folder);
        url->setEnabled(signedIn);
        upload->setEnabled(signedIn);
        uploadFolder->setEnabled(signedIn);
        account->setEnabled(!signedIn);
        back->setVisible(view()==Drive && stack.size()>1);
    }
    void filterFiles() {
        auto query = search->text().trimmed();
        QTreeWidgetItem *first = nullptr;
        int matches = 0;
        for (int i = 0; i < files->topLevelItemCount(); ++i) {
            auto row = files->topLevelItem(i);
            auto obj = row->data(0, Qt::UserRole).toJsonObject();
            bool match = row->text(0).contains(query, Qt::CaseInsensitive) ||
                field(obj, "drive_folder_name").contains(query, Qt::CaseInsensitive);
            row->setHidden(!match);
            if (match) {
                if (!first) first = row;
                ++matches;
            }
        }
        if (!files->currentItem() || files->currentItem()->isHidden())
            files->setCurrentItem(first);
        results->setText(query.isEmpty() ? QString() : QString("%1 matches").arg(matches));
        actions();
    }
    QLabel *results = label("");
    void fill(QJsonArray items) {
        files->clear();
        qint64 space = 0;
        for (const auto &entry: items) {
            auto obj = entry.toObject();
            bool local = !field(obj,"local").isEmpty(), folder = view()==Folders;
            if (view()==Offline && !local) continue;
            bool dir = field(obj,"mimeType")==folderMime;
            auto size = obj["size"].toVariant().toLongLong();
            if (local) space += size;
            QString statusText = dir ? "Folder" : local ? "Offline" : "Online only";
            if (folder) {
                statusText = !obj["enabled"].toBool() ? "Paused" : obj["syncing"].toBool() ? "Syncing" :
                    !field(obj,"last_error").isEmpty() ? "Check error" : "Linked";
            }
            auto row = new QTreeWidgetItem(files, {field(obj,folder?"local_path":"name"),
                statusText, folder ? QString::number(obj["file_count"].toInt()) : dir ? "" : bytes(size)});
            row->setData(0,Qt::UserRole,obj);
            row->setIcon(0,icon(dir || folder ? "folder" :
                QMimeDatabase().mimeTypeForName(field(obj,"mimeType")).genericIconName()));
            row->setIcon(1,icon(local ? "emblem-checked" : folder ? "folder-sync" : "folder-remote"));
            row->setToolTip(0,row->text(0));
            row->setToolTip(1,field(obj,"last_error"));
            row->setSizeHint(0,QSize(0,34));
        }
        int count = files->topLevelItemCount();
        content->setCurrentIndex(count ? 0 : 1);
        message->setText(QString::number(count) + (count==1 ? " item" : " items") +
                         (view()==Offline ? " · " + bytes(space) + " on disk" : ""));
        search->setVisible(count > 0);
        filterFiles();
        actions();
    }
    void reload() {
        if (job) return;
        files->clear();
        search->hide();
        search->clear();
        actions();
        content->setCurrentIndex(1);
        bool needsAuth = !signedIn && (view()==Drive || view()==Folders);
        account->setVisible(!needsAuth);
        art->setVisible(needsAuth);
        intro->setVisible(needsAuth);
        intro->setText("Connect Google Drive");
        connectBtn->setText(state["credentials"].toBool() ? "Sign in with Google…" : "Choose desktop JSON…");
        connectBtn->setVisible(needsAuth);
        guide->setVisible(needsAuth);
        link->setVisible(view()==Folders && signedIn);
        files->setHeaderLabels({"Name","Status",view()==Folders ? "Files" : "Size"});
        title->setText(view()==Drive ? stack.last().second : nav->currentItem()->text());
        hint->setText(QStringList{"Browse Google Drive. Double-click a video or song to stream it.",
            "Shortcuts in ~/2sync Drive take up very little space.",
            "These copies stay on this computer until you free their space.",
            "Changes and deletions sync in both directions."}.at(view()));
        if (needsAuth) {
            empty->setText("Choose your Google OAuth desktop client file, then sign in.\nYou can always open downloaded files from Offline.");
            message->setText("Google Drive is not connected.");
            return;
        }
        empty->setText(QStringList{"No files in this folder.","Save a link or add a Drive file to Dolphin.",
                                   "Choose Make available offline on a Drive file.","Link a local folder to start syncing."}.at(view()));
        if (view()==Folders) return fill(state["folders"].toArray());
        QString placeholder = empty->text();
        run(view()==Drive ? "list" : "local",stack.last().first,[this,placeholder](QJsonValue v){
            empty->setText(placeholder);
            fill(v.toArray());
        });
    }
    bool media(Object obj) {
        auto mime = field(obj,"mimeType");
        return mime.startsWith("audio/") || mime.startsWith("video/");
    }
    void activate(Object obj) {
        if (obj.isEmpty() || job) return;
        if (view()==Folders && obj.contains("local_path")) return dolphin(field(obj,"local_path"));
        if (field(obj,"mimeType")==folderMime) {
            stack.append({field(obj,"id"),field(obj,"name")});
            return reload();
        }
        if (!field(obj,"local").isEmpty()) {
            auto path = field(obj,"local");
            if (media(obj)) QProcess::startDetached("mpv",{"--no-config","--ytdl=no","--",path});
            else dolphin(path,true);
            if (view()==Drive) nav->setCurrentRow(Offline);
            else reload();
            return;
        }
        if (!media(obj)) {
            if (confirm("Make available offline?", "Download " + field(obj,"name") + " to open it in Dolphin?"))
                change("pin",obj);
            return;
        }
        run("play",field(obj,"id"),[this](QJsonValue){reload();});
    }
    void change(QString op, Object obj) {
        if (op=="free" && !confirm("Free up space?", "Remove only the verified offline copy of " +
                                   field(obj,"name") + "? The Drive file stays online.")) {
            if (view()!=Saved) nav->setCurrentRow(Saved);
            return;
        }
        if (op=="unlink" && !confirm("Unlink folder?", "Stop syncing this folder? Both copies will be kept.")) return;
        run(op, field(obj,"id"), [=,this](QJsonValue v){
            if (op=="bookmark") dolphin(field(v.toObject(),"link"),true);
            if (op=="pin") dolphin(v.toString(),true);
            if (op=="free" || op=="pin" || op=="bookmark") {
                if (view()!=Saved) nav->setCurrentRow(Saved);
                else reload();
            } else status();
        });
    }
    void syncPath(QString path) {
        if (path.isEmpty()) path = QFileDialog::getExistingDirectory(this,"Link folder");
        if (path.isEmpty()) return reload();
        path = QFileInfo(path).canonicalFilePath();
        for (auto value : state["folders"].toArray()) {
            Object obj = value.toObject();
            auto base = field(obj,"local_path");
            if (base == path || path.startsWith(base + "/")) {
                nav->setCurrentRow(Folders);
                if (obj["enabled"].toBool()) return change("sync",obj);
                if (confirm("Resume sync?", "Resume two-way sync for " + base + "?")) change("resume",obj);
                return;
            }
        }
        if (confirm("Link folder to Miralier?", path + "\n\nEdits and deletions will sync both ways with Google Drive."))
            run("link",path,[this](QJsonValue){nav->setCurrentRow(Folders); status();});
        else reload();
    }
    void saved(QJsonValue item) {
        nav->setCurrentRow(Saved);
        if (!job) reload();
        dolphin(field(item.toObject(),"link"),true);
    }
    void sendFile(QString path = {}) {
        if (path.isEmpty()) path = QFileDialog::getOpenFileName(this,"Upload to My Drive / 2sync Downloads");
        if (path.isEmpty()) return reload();
        run("upload",path,[this](QJsonValue v){saved(v);});
    }
    void sendFolder(QString path = {}) {
        if (path.isEmpty()) path = QFileDialog::getExistingDirectory(this,"Upload folder to 2sync Downloads");
        if (path.isEmpty()) return;
        QMessageBox dialog(QMessageBox::Question,"Upload folder",
            path + "\n\nCopy this folder and its subfolders to My Drive / 2sync Downloads once. "
            "Existing folders stay intact. Links and Miralier shortcuts are skipped.",
            QMessageBox::Cancel, this);
        dialog.setTextFormat(Qt::PlainText);
        auto *hidden = new QCheckBox("Include hidden files and folders", &dialog);
        dialog.setCheckBox(hidden);
        auto *go = dialog.addButton("Upload folder",QMessageBox::AcceptRole);
        dialog.exec();
        if (dialog.clickedButton()!=go) return reload();
        run("folder",path,[this](QJsonValue v){
            auto result = v.toObject();
            stack = {{"root","My Drive"},{field(result,"inbox"),"2sync Downloads"},
                     {field(result,"id"),field(result,"name")}};
            QString summary = QString("Uploaded %1 file(s) and %2 subfolder(s) to 2sync Downloads / %3.\n"
                                      "%4 item(s) skipped. No syncing was enabled.")
                        .arg(result["files"].toInt()).arg(result["folders"].toInt())
                        .arg(field(result,"name")).arg(result["skipped"].toInt());
            QMessageBox info(QMessageBox::Information,"Folder uploaded",summary,QMessageBox::Ok,this);
            info.setTextFormat(Qt::PlainText);
            info.exec();
            if (view()==Drive) reload(); else nav->setCurrentRow(Drive);
        },hidden->isChecked() ? "hidden" : "");
    }
    void updateSettings() {
        run("update-info","",[this](QJsonValue v){
            Object info=v.toObject();
            QDialog dialog(this);
            dialog.setWindowTitle("Miralier updates");
            auto *layout=new QVBoxLayout(&dialog);
            layout->addWidget(label(QString("Miralier for Linux · Desktop integration · Build %1").arg(info["build"].toInt()),2));
            auto *autoUpdate=new QCheckBox("Automatically install KDE updates daily");
            autoUpdate->setChecked(info["enabled"].toBool());
            layout->addWidget(autoUpdate);
            layout->addWidget(label("Updates come from thatboringcoder/2sync on GitHub.\n"
                                    "Reopen Miralier to use a newly installed version."));
            auto *buttons=new QDialogButtonBox(QDialogButtonBox::Close);
            auto *check=buttons->addButton("Check for updates",QDialogButtonBox::ActionRole);
            layout->addWidget(buttons);
            connect(check,&QPushButton::clicked,&dialog,&QDialog::accept);
            connect(buttons,&QDialogButtonBox::rejected,&dialog,&QDialog::reject);
            bool requested=dialog.exec()==QDialog::Accepted;
            auto checkNow=[this]{
                run("update","",[this](QJsonValue result){
                    message->setText(result.toString());
                    QMessageBox::information(this,"Miralier updates",result.toString());
                });
            };
            if (autoUpdate->isChecked()!=info["enabled"].toBool()) {
                run("toggle-update",autoUpdate->isChecked()?"on":"off",[this,requested,checkNow](QJsonValue v){
                    message->setText(v.toBool()?"Daily KDE updates enabled.":"Daily KDE updates disabled.");
                    if (requested) checkNow();
                });
            } else if (requested) checkNow();
        });
    }
    void sendUrl() {
        QDialog dialog(this);
        dialog.setWindowTitle("Save link to Drive");
        auto form = new QFormLayout(&dialog);
        auto input = new QLineEdit, name = new QLineEdit;
        input->setPlaceholderText("https://…");
        input->setMinimumWidth(380);
        form->addRow("Direct file link",input);
        form->addRow("Save as",name);
        form->addRow(label("My Drive / 2sync Downloads\nUses your connection without saving a full local copy."));
        auto buttons = new QDialogButtonBox(QDialogButtonBox::Save|QDialogButtonBox::Cancel);
        form->addRow(buttons);
        buttons->button(QDialogButtonBox::Save)->setEnabled(false);
        connect(input,&QLineEdit::textChanged,&dialog,[=](QString text){
            QUrl u(text.trimmed());
            if (!name->isModified()) name->setText(u.fileName());
            buttons->button(QDialogButtonBox::Save)->setEnabled(u.scheme()=="https" && !u.host().isEmpty());
        });
        connect(buttons,&QDialogButtonBox::accepted,&dialog,&QDialog::accept);
        connect(buttons,&QDialogButtonBox::rejected,&dialog,&QDialog::reject);
        if (!dialog.exec()) return reload();
        run("url",QUrl(input->text().trimmed()).toString(QUrl::FullyEncoded),
            [this](QJsonValue v){saved(v);},name->text().trimmed());
    }
public:
    Window(QStringList args) : pending(args) {
        setWindowTitle("Miralier");
        setWindowIcon(QIcon(":/miralier.png"));
        resize(1050,600);
        auto layout = new QVBoxLayout(this);
        layout->setContentsMargins(16,14,16,12);
        layout->setSpacing(12);
        auto top = new QHBoxLayout;
        layout->addLayout(top);
        auto brand = new QLabel;
        brand->setAccessibleName("Miralier");
        QPixmap script(":/wordmark.png");
        QPainter ink(&script);
        ink.setCompositionMode(QPainter::CompositionMode_SourceIn);
        ink.fillRect(script.rect(),palette().color(QPalette::WindowText));
        ink.end();
        script.setDevicePixelRatio(4);
        brand->setPixmap(script);
        top->addWidget(brand);
        top->addSpacing(18);
        url = button("insert-link","Save link to Drive…",top,[this]{sendUrl();});
        upload = button("go-up","Upload file…",top,[this]{sendFile();});
        uploadFolder = button("folder-upload","Upload folder…",top,[this]{sendFolder();});
        button("system-file-manager","Open in Dolphin",top,[]{
            if (QDir().mkpath(library)) dolphin();
        });
        top->addStretch();
        account = button("network-connect","Connect Google Drive…",top,[this]{accountSetup();});
        updates = button("system-software-update","Updates",top,[this]{updateSettings();});
        auto body = new QHBoxLayout;
        body->setSpacing(16);
        layout->addLayout(body,1);
        body->addWidget(nav);
        nav->setFixedWidth(185);
        nav->setIconSize(QSize(22,22));
        nav->setFrameShape(QFrame::NoFrame);
        for (auto entry : QList<QPair<QString,QString>>{{"folder-remote","My Drive"},
                {"folder-favorites","Dolphin library"},{"folder-download","Offline"},{"folder-sync","Synced folders"}}) {
            auto item = new QListWidgetItem(icon(entry.first),entry.second,nav);
            item->setSizeHint(QSize(165,44));
        }
        nav->setCurrentRow(Drive);
        auto right = new QVBoxLayout;
        body->addLayout(right,1);
        auto head = new QHBoxLayout;
        right->addLayout(head);
        back = button("go-up","Up",head,[this]{if (stack.size()>1) stack.removeLast(); reload();});
        title->setSizePolicy(QSizePolicy::Ignored,QSizePolicy::Preferred);
        head->addWidget(title,1);
        button("view-refresh","Refresh",head,[this]{status();});
        right->addWidget(hint);
        auto findBar = new QHBoxLayout;
        right->addLayout(findBar);
        findBar->addWidget(search, 1);
        findBar->addWidget(results);
        search->setPlaceholderText("Search this view");
        search->setClearButtonEnabled(true);
        search->hide();
        connect(search, &QLineEdit::textChanged, this, [this]{ filterFiles(); });
        auto find = new QShortcut(QKeySequence::Find, this);
        connect(find, &QShortcut::activated, this, [this]{ search->setFocus(); search->selectAll(); });
        right->addWidget(content,1);
        files->setRootIsDecorated(false);
        files->setHeaderLabels({"Name","Status","Size"});
        files->header()->setStretchLastSection(false);
        files->header()->setSectionResizeMode(0,QHeaderView::Stretch);
        files->setColumnWidth(1,155);
        files->setColumnWidth(2,110);
        files->setIconSize(QSize(22,22));
        files->setAlternatingRowColors(true);
        content->addWidget(files);
        auto blank = new QWidget;
        auto center = new QVBoxLayout(blank);
        center->addStretch();
        art->setPixmap(icon("folder-remote").pixmap(80,80));
        art->setAlignment(Qt::AlignCenter);
        center->addWidget(art);
        intro->setAlignment(Qt::AlignCenter);
        center->addWidget(intro);
        center->addSpacing(4);
        empty->setAlignment(Qt::AlignCenter);
        empty->setWordWrap(true);
        center->addWidget(empty);
        center->addSpacing(10);
        auto authBar = new QHBoxLayout;
        authBar->addStretch();
        connectBtn = button("network-connect","Connect Google Drive…",authBar,[this]{accountSetup();});
        guide = button("help-contents","Setup guide",authBar,[]{
            QDesktopServices::openUrl(QUrl("https://github.com/thatboringcoder/2sync/blob/main/docs/google-cloud-setup.md"));
        });
        authBar->addStretch();
        center->addLayout(authBar);
        center->addStretch();
        content->addWidget(blank);
        auto controls = new QHBoxLayout;
        right->addLayout(controls);
        open = button("document-open","Open",controls,[this]{activate(current());});
        save = button("bookmark-new","Add to Dolphin",controls,[this]{change("bookmark",current());});
        pin = button("go-down","Make available offline",controls,[this]{change("pin",current());});
        remove = button("drive-harddisk","Free up space",controls,[this]{change("free",current());});
        link = button("folder-new","Link folder…",controls,[this]{syncPath("");});
        sync = button("view-refresh","Sync now",controls,[this]{change("sync",current());});
        toggle = button("media-playback-pause","Pause",controls,[this]{
            change(current()["enabled"].toBool() ? "pause" : "resume",current());
        });
        unlink = button("edit-unlink","Unlink",controls,[this]{change("unlink",current());});
        controls->addStretch();
        auto foot = new QHBoxLayout;
        layout->addLayout(foot);
        message->setWordWrap(true);
        message->setMinimumWidth(180);
        foot->addWidget(message,1);
        bar->setMaximumWidth(240);
        foot->addWidget(bar);
        stop = button("process-stop","Stop",foot,[this]{cancel();});
        connect(nav,&QListWidget::currentRowChanged,this,[this]{
            if (job && job->property("listing").toBool()) {
                job->setProperty("navigate",true);
                cancel();
            } else reload();
        });
        connect(files,&QTreeWidget::itemSelectionChanged,this,[this]{actions();});
        connect(files,&QTreeWidget::itemActivated,this,[this]{activate(current());});
        connect(&poll,&QTimer::timeout,this,[this]{status(true);});
        reload();
        status();
    }
    void cancel() {
        if (!job) return;
        job->setProperty("cancel",true);
        job->terminate();
        QTimer::singleShot(2500,job,&QProcess::kill);
    }
    void closeEvent(QCloseEvent *e) override {
        if (job && job->property("updating").toBool()) {
            message->setText("Wait for the update check to finish before closing.");
            e->ignore();
            return;
        }
        if (job && stop->isVisible() && !confirm("Stop operation?", "Stop this operation and close Miralier?")) {
            e->ignore();
            return;
        }
        if (job) {
            auto p = job;
            p->disconnect(this);
            cancel();
            if (!p->waitForFinished(2000)) p->kill();
        }
    }
};

int main(int argc, char **argv) {
    QApplication app(argc,argv);
    app.setApplicationName("Miralier");
    if (QIcon::themeName().isEmpty() || QIcon::themeName()=="hicolor")
        QIcon::setThemeName("breeze");
    app.setDesktopFileName("2sync");
    auto args = app.arguments().mid(1);
    if (args == QStringList{"--self-test"}) return 0;
    Window window(args);
    window.show();
    if (qEnvironmentVariable("QT_QPA_PLATFORM")=="offscreen" && args.isEmpty()) {
        QTimer::singleShot(800,&window,[&]{
            if (qEnvironmentVariableIsSet("TWOSYNC_PREVIEW"))
                window.grab().save(qEnvironmentVariable("TWOSYNC_PREVIEW"));
            app.quit();
        });
    }
    return app.exec();
}
