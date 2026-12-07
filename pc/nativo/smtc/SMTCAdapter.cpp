// SMTCAdapter.cpp di JavaMediaTransportControls 0.0.3 (Selemba, licenza MIT: LICENZA-JMTC.txt), dal tag v0.0.3 di
// https://github.com/Selemba1000/JavaMediaTransportControls (src/main/sources). Differenze per Brotify:
// - ogni funzione esportata passa da `protetta`: un'eccezione C++ (hresult_error di WinRT, bad_alloc) che attraversa
//   JNA fa cadere tutto il programma Java; qui diventa il valore di ripiego della funzione;
// - init restituisce l'esito (0 riuscito, altrimenti il codice HRESULT) e non registra niente se qualcosa va storto;
// - prima di un init riuscito le altre funzioni non fanno niente: la sessione nulla sarebbe un accesso non valido, che
//   nessun try/catch ferma;
// - i gestori degli eventi di Windows catturano anche loro le eccezioni;
// - i get* di testo restituiscono una stringa che resta viva fino alla chiamata dopo (prima, il puntatore di una
//   stringa temporanea già distrutta); getMusicGenreAt non perde più memoria;
// - la copertina di setThumbnail vale solo per la sua chiamata: una che arriva tardi non va sul brano successivo.
// Nomi esportati, argomenti e numerazioni (stato, tipo, ripetizione) sono quelli di JMTC.
#include "SMTCAdapter.h"

// I codici HRESULT (S_OK, E_FAIL...): C++/WinRT da solo non include le intestazioni di Windows.
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>

#include <atomic>
#include <chrono>
#include <functional>
#include <mutex>
#include <new>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.Media.h>
#include <winrt/Windows.Media.Playback.h>
#include <winrt/Windows.Storage.h>
#include <winrt/Windows.Storage.Streams.h>

using namespace winrt;
using namespace Windows::Media;
using namespace Windows::Media::Playback;
using namespace Windows::Foundation::Collections;
using namespace Windows::Foundation;
using namespace Windows::Storage::Streams;
using namespace Windows::Storage;

static SystemMediaTransportControls smtc = nullptr;
static SystemMediaTransportControlsDisplayUpdater updater = nullptr;

static std::function<void()> onPlay = []() { smtc.PlaybackRate(2.0); };
static std::function<void()> onPause = []() { smtc.PlaybackRate(2.0); };
static std::function<void()> onStop = []() {};
static std::function<void()> onNext = []() {};
static std::function<void()> onPrevoius = []() {};

static std::function<void(long long)> onSeek = [](long long) {};

static std::function<void(double)> onRateChanged = [](double) {};
static std::function<void(bool)> onShuffleChanged = [](bool) {};
static std::function<void(unsigned int)> onLoopChanged = [](unsigned int) {};

static long long inizioLinea = 0;
static long long fineLinea = 0;
static long long seekStart = 0;
static long long seekEnd = 0;

static winrt::event_token button_revoker;
static winrt::event_token repeat_revoker;
static winrt::event_token rate_revoker;
static winrt::event_token shuffle_revoker;
static winrt::event_token position_revoker;

static std::atomic<bool> loaded = false;

// Il giro della copertina: setThumbnail e reset ne aprono uno nuovo, il gestore di Completed applica solo il suo.
// Il lucchetto tiene insieme il controllo del giro e la scrittura di immagine e loaded, così una chiamata nuova non
// può infilarsi fra i due.
static std::atomic<unsigned long long> giroCopertina = 0;
static std::mutex lucchettoCopertina;

// L'ultimo testo restituito da un get*: resta valido fino al get* di testo successivo.
static hstring ultimoTesto;

// Esegue corpo e restituisce ripiego se esce un'eccezione: nessuna eccezione C++ attraversa JNA.
template <typename T, typename F>
static T protetta(T ripiego, F&& corpo) noexcept
{
	try
	{
		return corpo();
	}
	catch (...)
	{
		return ripiego;
	}
}

template <typename F>
static void protetta(F&& corpo) noexcept
{
	try
	{
		corpo();
	}
	catch (...)
	{
	}
}

// La sessione dei controlli, o un'eccezione (presa da protetta) se init non è stato chiamato o non è riuscito.
static SystemMediaTransportControls const& controlli()
{
	if (!smtc) throw hresult_error(E_ILLEGAL_METHOD_CALL);
	return smtc;
}

static SystemMediaTransportControlsDisplayUpdater const& aggiornatore()
{
	updater = controlli().DisplayUpdater();
	return updater;
}

// Un testo che arriva da Java: un puntatore nullo diventa il testo vuoto invece di un accesso non valido.
static hstring testo(const wchar_t* t)
{
	return t ? hstring(t) : hstring();
}

static const wchar_t* tieni(hstring const& t)
{
	ultimoTesto = t;
	return ultimoTesto.c_str();
}

SMTC_API int init()
{
	if (smtc) return S_OK;
	try
	{
		winrt::init_apartment();

		auto mp = MediaPlayer();
		auto nuovi = mp.SystemMediaTransportControls();
		mp.CommandManager().IsEnabled(false);

		nuovi.IsPlayEnabled(true);
		nuovi.IsPauseEnabled(true);
		nuovi.PlaybackStatus(MediaPlaybackStatus::Closed);

		button_revoker = nuovi.ButtonPressed([](SystemMediaTransportControls const&, SystemMediaTransportControlsButtonPressedEventArgs const& args) {
			protetta([&] {
				switch (args.Button())
				{
				case SystemMediaTransportControlsButton::Play:
					onPlay();
					break;
				case SystemMediaTransportControlsButton::Pause:
					onPause();
					break;
				case SystemMediaTransportControlsButton::Stop:
					onStop();
					break;
				case SystemMediaTransportControlsButton::Next:
					onNext();
					break;
				case SystemMediaTransportControlsButton::Previous:
					onPrevoius();
					break;
				default:
					onStop();
					break;
				}
			});
		});

		repeat_revoker = nuovi.AutoRepeatModeChangeRequested(
			[](SystemMediaTransportControls const&, AutoRepeatModeChangeRequestedEventArgs const& args) {
				protetta([&] {
					switch (args.RequestedAutoRepeatMode())
					{
					case MediaPlaybackAutoRepeatMode::None:
						onLoopChanged(0);
						break;
					case MediaPlaybackAutoRepeatMode::Track:
						onLoopChanged(1);
						break;
					case MediaPlaybackAutoRepeatMode::List:
						onLoopChanged(2);
						break;
					}
				});
			}
		);

		rate_revoker = nuovi.PlaybackRateChangeRequested(
			[](SystemMediaTransportControls const&, PlaybackRateChangeRequestedEventArgs const& args) {
				protetta([&] { onRateChanged(args.RequestedPlaybackRate()); });
			}
		);

		shuffle_revoker = nuovi.ShuffleEnabledChangeRequested(
			[](SystemMediaTransportControls const&, ShuffleEnabledChangeRequestedEventArgs const& args) {
				protetta([&] { onShuffleChanged(args.RequestedShuffleEnabled()); });
			}
		);

		position_revoker = nuovi.PlaybackPositionChangeRequested(
			[](SystemMediaTransportControls const&, PlaybackPositionChangeRequestedEventArgs const& args) {
				protetta([&] { onSeek(std::chrono::duration_cast<std::chrono::milliseconds>(args.RequestedPlaybackPosition()).count()); });
			}
		);

		smtc = nuovi;
		return S_OK;
	}
	catch (hresult_error const& e)
	{
		return e.code();
	}
	catch (std::bad_alloc const&)
	{
		return E_OUTOFMEMORY;
	}
	catch (...)
	{
		return E_FAIL;
	}
}

SMTC_API void setOnPlay(void(*onplay)())
{
	protetta([&] { onPlay = onplay; });
}

SMTC_API void setOnPause(void(*onpause)())
{
	protetta([&] { onPause = onpause; });
}

SMTC_API void setOnStop(void(*onstop)())
{
	protetta([&] { onStop = onstop; });
}

SMTC_API void setOnNext(void(*onnext)())
{
	protetta([&] { onNext = onnext; });
}

SMTC_API void setOnPrevious(void(*onprevious)())
{
	protetta([&] { onPrevoius = onprevious; });
}

SMTC_API void setOnSeek(void(*onseek)(long long))
{
	protetta([&] { onSeek = onseek; });
}

SMTC_API void setOnRateChanged(void(*onrate)(double))
{
	protetta([&] { onRateChanged = onrate; });
}

SMTC_API void setOnShuffleChanged(void(*onshuffle)(bool))
{
	protetta([&] { onShuffleChanged = onshuffle; });
}

SMTC_API void setOnLoopChanged(void(*onloop)(unsigned int))
{
	protetta([&] { onLoopChanged = onloop; });
}

SMTC_API void revokeCallbacks()
{
	protetta([] {
		auto const& s = controlli();
		s.ButtonPressed(button_revoker);
		s.AutoRepeatModeChangeRequested(repeat_revoker);
		s.PlaybackRateChangeRequested(rate_revoker);
		s.ShuffleEnabledChangeRequested(shuffle_revoker);
		s.PlaybackPositionChangeRequested(position_revoker);
	});
}

SMTC_API bool getEnabled()
{
	return protetta(false, [] { return controlli().IsEnabled(); });
}

SMTC_API void setEnabled(bool enabled)
{
	protetta([&] { controlli().IsEnabled(enabled); });
}

SMTC_API bool getNextEnabled()
{
	return protetta(false, [] { return controlli().IsNextEnabled(); });
}

SMTC_API void setNextEnabled(bool enabled)
{
	protetta([&] { controlli().IsNextEnabled(enabled); });
}

SMTC_API bool getPreviousEnabled()
{
	return protetta(false, [] { return controlli().IsPreviousEnabled(); });
}

SMTC_API void setPreviousEnabled(bool enabled)
{
	protetta([&] { controlli().IsPreviousEnabled(enabled); });
}

SMTC_API bool getPlayEnabled()
{
	return protetta(false, [] { return controlli().IsPlayEnabled(); });
}

SMTC_API void setPlayEnabled(bool enabled)
{
	protetta([&] { controlli().IsPlayEnabled(enabled); });
}

SMTC_API bool getPauseEnabled()
{
	return protetta(false, [] { return controlli().IsPauseEnabled(); });
}

SMTC_API void setPauseEnabled(bool enabled)
{
	protetta([&] { controlli().IsPauseEnabled(enabled); });
}

SMTC_API bool getStopEnabled()
{
	return protetta(false, [] { return controlli().IsStopEnabled(); });
}

SMTC_API void setStopEnabled(bool enabled)
{
	protetta([&] { controlli().IsStopEnabled(enabled); });
}

SMTC_API double getRate()
{
	return protetta(1.0, [] { return controlli().PlaybackRate(); });
}

SMTC_API void setRate(double rate)
{
	protetta([&] { controlli().PlaybackRate(rate); });
}

SMTC_API bool getShuffle()
{
	return protetta(false, [] { return controlli().ShuffleEnabled(); });
}

SMTC_API void setShuffle(bool shuffle)
{
	protetta([&] { controlli().ShuffleEnabled(shuffle); });
}

SMTC_API unsigned int getLoop()
{
	return protetta(0u, [] {
		switch (controlli().AutoRepeatMode())
		{
		case MediaPlaybackAutoRepeatMode::Track:
			return 1u;
		case MediaPlaybackAutoRepeatMode::List:
			return 2u;
		default:
			return 0u;
		}
	});
}

SMTC_API void setLoop(unsigned int loop)
{
	protetta([&] {
		switch (loop)
		{
		case 0:
			controlli().AutoRepeatMode(MediaPlaybackAutoRepeatMode::None);
			break;
		case 1:
			controlli().AutoRepeatMode(MediaPlaybackAutoRepeatMode::Track);
			break;
		case 2:
			controlli().AutoRepeatMode(MediaPlaybackAutoRepeatMode::List);
			break;
		}
	});
}

SMTC_API unsigned int getPlaybackState()
{
	return protetta(static_cast<unsigned int>(-1), [] {
		switch (controlli().PlaybackStatus())
		{
		case MediaPlaybackStatus::Closed:
			return 0u;
		case MediaPlaybackStatus::Paused:
			return 1u;
		case MediaPlaybackStatus::Stopped:
			return 2u;
		case MediaPlaybackStatus::Playing:
			return 3u;
		case MediaPlaybackStatus::Changing:
			return 4u;
		default:
			return static_cast<unsigned int>(-1);
		}
	});
}

SMTC_API void setPlaybackState(unsigned int state)
{
	protetta([&] {
		switch (state)
		{
		case 0:
			controlli().PlaybackStatus(MediaPlaybackStatus::Closed);
			break;
		case 1:
			controlli().PlaybackStatus(MediaPlaybackStatus::Paused);
			break;
		case 2:
			controlli().PlaybackStatus(MediaPlaybackStatus::Stopped);
			break;
		case 3:
			controlli().PlaybackStatus(MediaPlaybackStatus::Playing);
			break;
		case 4:
			controlli().PlaybackStatus(MediaPlaybackStatus::Changing);
			break;
		default:
			controlli().PlaybackStatus(MediaPlaybackStatus::Stopped);
			break;
		}
	});
}

SMTC_API void setTimelineProperties(long long pstart, long long pend, long long pseekStart, long long pseekEnd)
{
	protetta([&] {
		inizioLinea = pstart;
		fineLinea = pend;
		seekStart = pseekStart;
		seekEnd = pseekEnd;
	});
}

SMTC_API void setPosition(long long position)
{
	protetta([&] {
		auto properties = SystemMediaTransportControlsTimelineProperties();
		properties.StartTime(std::chrono::milliseconds(inizioLinea));
		properties.EndTime(std::chrono::milliseconds(fineLinea));
		properties.MinSeekTime(std::chrono::milliseconds(seekStart));
		properties.MaxSeekTime(std::chrono::milliseconds(seekEnd));
		properties.Position(std::chrono::milliseconds(position));
		controlli().UpdateTimelineProperties(properties);
	});
}

SMTC_API void update()
{
	protetta([] { aggiornatore().Update(); });
}

// Anche reset apre un giro nuovo: la copertina ancora in volo del brano di prima non ricompare dopo ClearAll.
SMTC_API void reset()
{
	protetta([] {
		auto& u = aggiornatore();
		{
			std::lock_guard<std::mutex> chiuso(lucchettoCopertina);
			++giroCopertina;
			loaded = false;
		}
		u.ClearAll();
	});
}

SMTC_API int getMediaType()
{
	return protetta(-1, [] {
		switch (aggiornatore().Type())
		{
		case MediaPlaybackType::Unknown:
			return 3;
		case MediaPlaybackType::Music:
			return 0;
		case MediaPlaybackType::Video:
			return 1;
		case MediaPlaybackType::Image:
			return 2;
		default:
			return -1;
		}
	});
}

SMTC_API void setMediaType(int type)
{
	protetta([&] {
		auto const& u = aggiornatore();
		switch (type)
		{
		case 0:
			u.Type(MediaPlaybackType::Music);
			break;
		case 1:
			u.Type(MediaPlaybackType::Video);
			break;
		case 2:
			u.Type(MediaPlaybackType::Image);
			break;
		case 3:
			u.Type(MediaPlaybackType::Unknown);
			break;
		}
	});
}

SMTC_API bool thumbnailLoaded()
{
	return protetta(false, [] { return loaded.load(); });
}

// La copertina si apre in un thread di Windows: anche il suo gestore cattura le eccezioni (file sparito, percorso
// sbagliato), e in quel caso thumbnailLoaded resta falso. Ogni chiamata prende il suo giro e il gestore applica solo
// se è ancora il giro corrente: una copertina che arriva tardi (Brotify la aspetta al massimo 2 secondi) non finisce
// sul brano dopo e non mette loaded a vero per lui. Il lucchetto non si tiene mentre parte GetFileFromPathAsync:
// se l'operazione è già finita, Completed chiama il gestore subito, in questo stesso thread.
SMTC_API void setThumbnail(const wchar_t* thumbnail)
{
	protetta([&] {
		controlli();
		unsigned long long giro;
		{
			std::lock_guard<std::mutex> chiuso(lucchettoCopertina);
			giro = ++giroCopertina;
			loaded = false;
		}
		StorageFile::GetFileFromPathAsync(testo(thumbnail)).Completed(
			[giro](IAsyncOperation<StorageFile> const& result, AsyncStatus) {
				protetta([&] {
					if (giro != giroCopertina.load()) return;
					auto immagine = RandomAccessStreamReference::CreateFromFile(result.GetResults());
					std::lock_guard<std::mutex> chiuso(lucchettoCopertina);
					if (giro != giroCopertina.load()) return;
					controlli().DisplayUpdater().Thumbnail(immagine);
					loaded = true;
				});
			}
		);
	});
}

SMTC_API const wchar_t* getMusicTitle()
{
	return protetta<const wchar_t*>(L"", [] { return tieni(aggiornatore().MusicProperties().Title()); });
}

SMTC_API void setMusicTitle(const wchar_t* title)
{
	protetta([&] { aggiornatore().MusicProperties().Title(testo(title)); });
}

SMTC_API const wchar_t* getMusicArtist()
{
	return protetta<const wchar_t*>(L"", [] { return tieni(aggiornatore().MusicProperties().Artist()); });
}

SMTC_API void setMusicArtist(const wchar_t* artist)
{
	protetta([&] { aggiornatore().MusicProperties().Artist(testo(artist)); });
}

SMTC_API const wchar_t* getMusicAlbumTitle()
{
	return protetta<const wchar_t*>(L"", [] { return tieni(aggiornatore().MusicProperties().AlbumTitle()); });
}

SMTC_API void setMusicAlbumTitle(const wchar_t* title)
{
	protetta([&] { aggiornatore().MusicProperties().AlbumTitle(testo(title)); });
}

SMTC_API const wchar_t* getMusicAlbumArtist()
{
	return protetta<const wchar_t*>(L"", [] { return tieni(aggiornatore().MusicProperties().AlbumArtist()); });
}

SMTC_API void setMusicAlbumArtist(const wchar_t* artist)
{
	protetta([&] { aggiornatore().MusicProperties().AlbumArtist(testo(artist)); });
}

SMTC_API unsigned int getMusicGenresSize()
{
	return protetta(0u, [] { return aggiornatore().MusicProperties().Genres().Size(); });
}

SMTC_API const wchar_t* getMusicGenreAt(unsigned int i)
{
	return protetta<const wchar_t*>(L"", [&] { return tieni(aggiornatore().MusicProperties().Genres().GetAt(i)); });
}

SMTC_API void addMusicGenre(const wchar_t* genre)
{
	protetta([&] { aggiornatore().MusicProperties().Genres().Append(testo(genre)); });
}

SMTC_API void clearMusicGenres()
{
	protetta([] { aggiornatore().MusicProperties().Genres().Clear(); });
}

SMTC_API unsigned int getMusicAlbumTrackCount()
{
	return protetta(0u, [] { return aggiornatore().MusicProperties().AlbumTrackCount(); });
}

SMTC_API void setMusicAlbumTrackCount(unsigned int tracks)
{
	protetta([&] { aggiornatore().MusicProperties().AlbumTrackCount(tracks); });
}

SMTC_API unsigned int getMusicTrack()
{
	return protetta(0u, [] { return aggiornatore().MusicProperties().TrackNumber(); });
}

SMTC_API void setMusicTrack(unsigned int track)
{
	protetta([&] { aggiornatore().MusicProperties().TrackNumber(track); });
}
